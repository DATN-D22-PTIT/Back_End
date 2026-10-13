package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.client.FloodClient;
import com.weather.service1.client.OpenMeteoClient;
import com.weather.service1.component.HazardScales;
import com.weather.service1.component.IngestionRecorder;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.constant.WeatherSources;
import com.weather.service1.dto.response.FloodListResponse;
import com.weather.service1.dto.response.FloodStationResponse;
import com.weather.service1.mapper.FloodMapper;
import com.weather.service1.model.FloodOutlook;
import com.weather.service1.model.RiverDischarge;
import com.weather.service1.model.RiverStation;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.repository.RiverDischargeRepository;
import com.weather.service1.repository.RiverStationRepository;
import com.weather.service1.service.FloodService;
import com.weather.service1.util.StatsUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Lũ sông: job hằng ngày gọi {@link FloodClient#daily} cho mọi trạm và ghi đè river_discharge; job ngưỡng gọi
 * {@link FloodClient#history} cho vài trạm mỗi lượt và $set thresholds (P50 / P90 / P98, {@link StatsUtils#percentile}) vào
 * river_stations. Mức theo {@link HazardScales#floodLevel}. API đọc MongoDB.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FloodServiceImpl implements FloodService {

    private final FloodClient client;
    private final RiverStationRepository stationRepository;
    private final RiverDischargeRepository dischargeRepository;
    private final FloodMapper mapper;
    private final HazardScales scales;
    private final IngestionRecorder recorder;
    private final AppProperties props;

    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean thresholdRunning = new AtomicBoolean();

    @Override
    public int runRefreshJob() {
        if (!running.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        AppProperties.FloodProps fp = props.getFlood();
        try {
            List<AppProperties.RiverStationProps> stations = fp.getStations();
            upsertStations(stations);
            List<FloodClient.StationDaily> results = client.daily(locations(stations), fp.getPastDays(), fp.getForecastDays());
            Instant issuedAt = Instant.now();
            List<RiverDischarge> docs = new ArrayList<>();
            for (int i = 0; i < results.size(); i++) {
                AppProperties.RiverStationProps st = stations.get(i);
                docs.add(mapper.toDischarge(st.getId(), st.getProvinceCode(), results.get(i), issuedAt));
            }
            dischargeRepository.replaceAll(docs);
            if (!stations.isEmpty()) {
                List<String> ids = stations.stream().map(AppProperties.RiverStationProps::getId).toList();
                dischargeRepository.deleteByIdNotIn(ids);
                stationRepository.deleteByIdNotIn(ids);
            }
            recorder.record(WeatherDataSource.OPEN_METEO_FLOOD, WeatherJobs.FLOOD_DISCHARGE, started, IngestionRecorder.PROCESSED,
                    null, Map.of("requested", stations.size(), "written", docs.size()));
            markSource(true);
            log.info("Lũ sông: ghi lưu lượng {} trạm river_discharge", docs.size());
            return docs.size();
        } catch (RuntimeException e) {
            log.warn("Job lũ sông lỗi: {}", e.toString());
            recorder.record(WeatherDataSource.OPEN_METEO_FLOOD, WeatherJobs.FLOOD_DISCHARGE, started, IngestionRecorder.FAILED,
                    e.getMessage(), Map.of());
            markSource(false);
            return 0;
        } finally {
            running.set(false);
        }
    }

    @Override
    public int runThresholdJob() {
        if (!thresholdRunning.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        AppProperties.FloodProps fp = props.getFlood();
        int done = 0;
        int failed = 0;
        try {
            List<AppProperties.RiverStationProps> stations = fp.getStations();
            upsertStations(stations);
            Map<String, RiverStation> stored = stationRepository.findAll().stream()
                    .collect(Collectors.toMap(RiverStation::getId, Function.identity()));
            Instant expired = Instant.now().minus(fp.getThresholdRefresh());
            List<AppProperties.RiverStationProps> due = stations.stream().filter(st -> {
                RiverStation s = stored.get(st.getId());
                RiverStation.Thresholds t = s == null ? null : s.getThresholds();
                return t == null || t.computedAt() == null || t.computedAt().isBefore(expired);
            }).limit(Math.max(0, fp.getThresholdBatch())).toList();
            if (due.isEmpty()) {
                return 0;
            }
            LocalDate end = LocalDate.now(zone()).minusDays(1);
            LocalDate start = end.minusYears(Math.max(1, fp.getThresholdYears())).plusDays(1);
            for (AppProperties.RiverStationProps st : due) {
                if (done + failed > 0) {
                    sleep(fp.getRequestDelay().toMillis());
                }
                try {
                    List<FloodClient.Day> history = client.history(new OpenMeteoClient.Location(st.getId(), st.getLat(), st.getLon()),
                            start, end);
                    double[] values = history.stream().map(FloodClient.Day::discharge).filter(Objects::nonNull)
                            .mapToDouble(Double::doubleValue).toArray();
                    if (values.length == 0) {
                        throw new IllegalStateException("không có ngày nào có lưu lượng");
                    }
                    RiverStation.Thresholds t = new RiverStation.Thresholds(round1(StatsUtils.percentile(values, 0.50)),
                            round1(StatsUtils.percentile(values, 0.90)), round1(StatsUtils.percentile(values, 0.98)),
                            start.toString(), end.toString(), values.length, Instant.now());
                    stationRepository.setThresholds(st.getId(), t);
                    done++;
                    log.info("Ngưỡng lưu lượng {} ({} ngày): P50 {}, P90 {}, P98 {} m³/s", st.getId(), values.length, t.p50(),
                            t.p90(), t.p98());
                } catch (RuntimeException e) {
                    failed++;
                    log.warn("Không tính được ngưỡng lưu lượng {}: {}", st.getId(), e.getMessage());
                }
            }
            recorder.record(WeatherDataSource.OPEN_METEO_FLOOD, WeatherJobs.FLOOD_THRESHOLDS, started,
                    failed > 0 && done == 0 ? IngestionRecorder.FAILED : IngestionRecorder.PROCESSED, null,
                    Map.of("due", due.size(), "computed", done, "failed", failed, "from", start.toString(), "to", end.toString()));
            markSource(done > 0 || failed == 0);
            return done;
        } catch (RuntimeException e) {
            log.warn("Job ngưỡng lưu lượng lỗi: {}", e.toString());
            recorder.record(WeatherDataSource.OPEN_METEO_FLOOD, WeatherJobs.FLOOD_THRESHOLDS, started, IngestionRecorder.FAILED,
                    e.getMessage(), Map.of());
            return done;
        } finally {
            thresholdRunning.set(false);
        }
    }

    @Override
    public Optional<Instant> latestIssue() {
        return dischargeRepository.findFirstByOrderByIssuedAtDesc().map(RiverDischargeRepository.IssuedAtView::getIssuedAt);
    }

    @Override
    public FloodListResponse stations() {
        Data data = load();
        LocalDate today = LocalDate.now(zone());
        LocalDate outlookEnd = today.plusDays(Math.max(1, props.getFlood().getOutlookDays()));
        List<FloodListResponse.Station> out = new ArrayList<>();
        for (RiverStation s : data.stations()) {
            List<RiverDischarge.Day> days = data.daily(s.getId());
            RiverDischarge.Day todayDay = days.stream().filter(d -> today.toString().equals(d.date())).findFirst().orElse(null);
            RiverDischarge.Day peak = days.stream()
                    .filter(d -> d.discharge() != null && inRange(d.date(), today, outlookEnd))
                    .max(Comparator.comparing(RiverDischarge.Day::discharge)).orElse(null);
            out.add(mapper.toListStation(s, todayDay, scales.floodLevel(todayDay == null ? null : todayDay.discharge(),
                    s.getThresholds()), peak, scales.floodLevel(peak == null ? null : peak.discharge(), s.getThresholds())));
        }
        return mapper.toList(data.issuedAt(), WeatherSources.OPEN_METEO_GLOFAS_LABEL, out);
    }

    @Override
    public FloodStationResponse station(String id, Integer days) {
        String key = id == null ? "" : id.trim();
        AppProperties.FloodProps fp = props.getFlood();
        AppProperties.RiverStationProps cfg = fp.getStations().stream().filter(st -> st.getId().equalsIgnoreCase(key))
                .findFirst().orElseThrow(() -> AppException.notFound("flood.station.notFound", key));
        int count = Math.min(Math.max(1, fp.getMaxDays()), Math.max(1, days == null ? fp.getDefaultDays() : days));
        RiverStation s = stationRepository.findById(cfg.getId()).orElseGet(() -> toStation(cfg, null));
        RiverDischarge d = dischargeRepository.findById(cfg.getId()).orElse(null);
        LocalDate today = LocalDate.now(zone());
        LocalDate from = today.minusDays(Math.max(0, fp.getPastDays()));
        LocalDate to = today.plusDays(count);
        List<RiverDischarge.Day> all = d == null || d.getDaily() == null ? List.of() : d.getDaily();
        List<FloodStationResponse.Day> daily = all.stream()
                .filter(x -> inRange(x.date(), from, to))
                .map(x -> mapper.toDay(x, x.date().compareTo(today.toString()) >= 0))
                .toList();
        RiverDischarge.Day todayDay = all.stream().filter(x -> today.toString().equals(x.date())).findFirst().orElse(null);
        return mapper.toDetail(s, scales.floodLevel(todayDay == null ? null : todayDay.discharge(), s.getThresholds()),
                d == null ? null : d.getIssuedAt(), WeatherSources.OPEN_METEO_GLOFAS_LABEL, daily);
    }

    @Override
    public List<FloodOutlook> outlook() {
        Data data = load();
        return data.stations().stream()
                .map(s -> new FloodOutlook(s.getId(), s.getProvinceCode(), s.getThresholds(), data.daily(s.getId())))
                .toList();
    }

    /** Trạm theo thứ tự cấu hình (chưa có bản ghi: thông tin cấu hình, chưa có ngưỡng) + lưu lượng mới nhất. */
    private Data load() {
        Map<String, RiverStation> stored = stationRepository.findAll().stream()
                .collect(Collectors.toMap(RiverStation::getId, Function.identity()));
        Map<String, RiverDischarge> discharge = dischargeRepository.findAll().stream()
                .collect(Collectors.toMap(RiverDischarge::getId, Function.identity()));
        List<RiverStation> stations = props.getFlood().getStations().stream()
                .map(cfg -> stored.getOrDefault(cfg.getId(), toStation(cfg, null))).toList();
        Instant issuedAt = discharge.values().stream().map(RiverDischarge::getIssuedAt).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
        return new Data(stations, discharge, issuedAt);
    }

    private void upsertStations(List<AppProperties.RiverStationProps> stations) {
        Instant now = Instant.now();
        stationRepository.upsertInfo(stations.stream().map(st -> toStation(st, now)).toList());
    }

    private RiverStation toStation(AppProperties.RiverStationProps st, Instant updatedAt) {
        return mapper.toStation(st.getId(), st.getName(), st.getRiver(), st.getProvinceCode(), st.getLat(), st.getLon(),
                st.getReferenceDischarge(), updatedAt);
    }

    private static List<OpenMeteoClient.Location> locations(List<AppProperties.RiverStationProps> stations) {
        return stations.stream().map(st -> new OpenMeteoClient.Location(st.getId(), st.getLat(), st.getLon())).toList();
    }

    /** date (yyyy-MM-dd) trong [from, to). */
    private static boolean inRange(String date, LocalDate from, LocalDate to) {
        return date != null && date.compareTo(from.toString()) >= 0 && date.compareTo(to.toString()) < 0;
    }

    private ZoneId zone() {
        return ZoneId.of(props.getWeather().getTimezone());
    }

    private static Double round1(Double v) {
        return v == null ? null : Math.round(v * 10) / 10.0;
    }

    private static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void markSource(boolean ok) {
        recorder.markSource(WeatherDataSource.openMeteoFlood(props.getFlood().getUrl(), Instant.now()), ok);
    }

    /** Trạm + lưu lượng theo mã trạm + lượt mới nhất. */
    private record Data(List<RiverStation> stations, Map<String, RiverDischarge> discharge, Instant issuedAt) {

        List<RiverDischarge.Day> daily(String id) {
            RiverDischarge d = discharge.get(id);
            return d == null || d.getDaily() == null ? List.of() : d.getDaily();
        }
    }
}
