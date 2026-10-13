package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.commons.i18n.Messages;
import com.weather.service1.client.MarineClient;
import com.weather.service1.client.OpenMeteoClient;
import com.weather.service1.component.HazardScales;
import com.weather.service1.component.IngestionRecorder;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.constant.WeatherSources;
import com.weather.service1.dto.response.MarineListResponse;
import com.weather.service1.dto.response.MarinePointResponse;
import com.weather.service1.mapper.MarineMapper;
import com.weather.service1.model.MarineForecast;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.repository.MarineForecastRepository;
import com.weather.service1.service.MarineService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dự báo biển: job gọi {@link MarineClient} cho mọi điểm của app.marine.points và ghi đè marine_forecasts; API đọc MongoDB
 * (danh sách: chỉ giờ hiện tại của mỗi điểm qua $filter; chi tiết: cả bản ghi một điểm). Tên điểm COAST = tên tỉnh, điểm SEA
 * dịch theo khóa marine.point.&lt;nameKey&gt;; trạng thái biển / cảnh báo sóng theo {@link HazardScales}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MarineServiceImpl implements MarineService {

    private final MarineClient client;
    private final MarineForecastRepository repository;
    private final MarineMapper mapper;
    private final HazardScales scales;
    private final UnitCatalog catalog;
    private final Messages messages;
    private final IngestionRecorder recorder;
    private final AppProperties props;

    private final AtomicBoolean running = new AtomicBoolean();

    @Override
    public int runRefreshJob() {
        if (!running.compareAndSet(false, true)) {
            return -1;
        }
        Instant started = Instant.now();
        AppProperties.MarineProps marine = props.getMarine();
        try {
            List<AppProperties.MarinePoint> points = marine.getPoints();
            List<OpenMeteoClient.Location> locations = points.stream()
                    .map(p -> new OpenMeteoClient.Location(p.getId(), p.getLat(), p.getLon())).toList();
            List<MarineClient.PointForecast> results = client.forecast(locations);
            Instant issuedAt = Instant.now();
            List<MarineForecast> docs = new ArrayList<>();
            int missing = 0;
            for (int i = 0; i < results.size(); i++) {
                AppProperties.MarinePoint p = points.get(i);
                MarineClient.PointForecast f = results.get(i);
                missing += (int) f.hours().stream().filter(h -> h.waveHeight() == null).count();
                docs.add(mapper.toModel(p.getId(), provinceCode(p), p.getKind(), p.getLat(), p.getLon(), f, issuedAt));
            }
            if (!docs.isEmpty()) {
                repository.replaceAll(docs);
                repository.deleteByIdNotIn(points.stream().map(AppProperties.MarinePoint::getId).toList());
            }
            recorder.record(WeatherDataSource.OPEN_METEO_MARINE, WeatherJobs.MARINE_FORECAST, started, IngestionRecorder.PROCESSED,
                    null, Map.of("requested", locations.size(), "written", docs.size(), "hoursWithoutWave", missing));
            markSource(true);
            log.info("Dự báo biển: ghi {} điểm marine_forecasts ({} giờ thiếu độ cao sóng)", docs.size(), missing);
            return docs.size();
        } catch (RuntimeException e) {
            log.warn("Job dự báo biển lỗi: {}", e.toString());
            recorder.record(WeatherDataSource.OPEN_METEO_MARINE, WeatherJobs.MARINE_FORECAST, started, IngestionRecorder.FAILED,
                    e.getMessage(), Map.of());
            markSource(false);
            return 0;
        } finally {
            running.set(false);
        }
    }

    @Override
    public Optional<Instant> latestIssue() {
        return repository.findFirstByOrderByIssuedAtDesc().map(MarineForecastRepository.IssuedAtView::getIssuedAt);
    }

    @Override
    public MarineListResponse points() {
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);
        Map<String, MarineForecast> byId = repository.findAllWithHoursBetween(hour, hour.plus(1, ChronoUnit.HOURS)).stream()
                .collect(Collectors.toMap(MarineForecast::getId, Function.identity(), (a, b) -> a));
        List<MarineListResponse.Point> out = new ArrayList<>();
        Instant generatedAt = null;
        for (AppProperties.MarinePoint p : props.getMarine().getPoints()) {
            MarineForecast f = byId.getOrDefault(p.getId(), placeholder(p));
            MarineForecast.Hour h = f.getHourly() == null || f.getHourly().isEmpty() ? null : f.getHourly().get(0);
            Double wave = h == null ? null : h.waveHeight();
            out.add(mapper.toListPoint(f, name(p), h, scales.seaState(wave), scales.seaWarning(wave)));
            if (f.getIssuedAt() != null && (generatedAt == null || f.getIssuedAt().isAfter(generatedAt))) {
                generatedAt = f.getIssuedAt();
            }
        }
        return mapper.toList(generatedAt, WeatherSources.OPEN_METEO_MARINE_LABEL, out);
    }

    @Override
    public MarinePointResponse point(String id, Integer hours) {
        String key = id == null ? "" : id.trim();
        AppProperties.MarinePoint p = props.getMarine().getPoints().stream().filter(x -> x.getId().equalsIgnoreCase(key))
                .findFirst().orElseThrow(() -> AppException.notFound("marine.point.notFound", key));
        return detail(p, hours);
    }

    @Override
    public Optional<MarinePointResponse> nearest(String provinceCode, Integer hours) {
        String code = provinceCode == null ? "" : provinceCode.trim();
        catalog.province(code).orElseThrow(() -> AppException.notFound("boundary.province.notFound", code));
        return props.getMarine().getPoints().stream()
                .filter(p -> MarineForecast.KIND_COAST.equals(p.getKind()) && code.equals(p.getProvinceCode()))
                .findFirst().map(p -> detail(p, hours));
    }

    @Override
    public Map<String, List<MarineForecast.Hour>> coastalHours(Instant from, Instant to) {
        Map<String, List<MarineForecast.Hour>> out = new LinkedHashMap<>();
        for (MarineForecast f : repository.findAllWithHoursBetween(from, to)) {
            if (MarineForecast.KIND_COAST.equals(f.getKind()) && f.getProvinceCode() != null && f.getHourly() != null) {
                out.put(f.getProvinceCode(), f.getHourly());
            }
        }
        return out;
    }

    private MarinePointResponse detail(AppProperties.MarinePoint p, Integer hours) {
        AppProperties.MarineProps marine = props.getMarine();
        int max = Math.max(1, marine.getMaxHours());
        int count = Math.min(max, Math.max(1, hours == null ? marine.getDefaultHours() : hours));
        MarineForecast f = repository.findById(p.getId()).orElseGet(() -> placeholder(p));
        Instant hourStart = Instant.now().truncatedTo(ChronoUnit.HOURS);
        LocalDate today = LocalDate.ofInstant(hourStart, ZoneId.of(props.getWeather().getTimezone()));
        List<MarinePointResponse.Hour> hourly = (f.getHourly() == null ? List.<MarineForecast.Hour>of() : f.getHourly()).stream()
                .filter(h -> h.time() != null && !h.time().isBefore(hourStart))
                .sorted(Comparator.comparing(MarineForecast.Hour::time))
                .limit(count)
                .map(h -> mapper.toHour(h, scales.seaState(h.waveHeight()), scales.seaWarning(h.waveHeight())))
                .toList();
        List<MarinePointResponse.Day> daily = (f.getDaily() == null ? List.<MarineForecast.Day>of() : f.getDaily()).stream()
                .filter(d -> d.date() != null && d.date().compareTo(today.toString()) >= 0)
                .map(mapper::toDay)
                .toList();
        return mapper.toDetail(mapper.toPointRef(f, name(p)), f.getIssuedAt(), WeatherSources.OPEN_METEO_MARINE_LABEL, hourly, daily);
    }

    /** Điểm cấu hình chưa có bản ghi (job chưa chạy): chỉ thông tin điểm. */
    private static MarineForecast placeholder(AppProperties.MarinePoint p) {
        return MarineForecast.builder().id(p.getId()).provinceCode(provinceCode(p)).kind(p.getKind())
                .lat(p.getLat()).lon(p.getLon()).hourly(List.of()).daily(List.of()).build();
    }

    /** Điểm COAST: tên tỉnh; điểm SEA: marine.point.&lt;nameKey&gt; theo ngôn ngữ của request. */
    private String name(AppProperties.MarinePoint p) {
        if (p.getNameKey() != null && !p.getNameKey().isBlank()) {
            return messages.get("marine.point." + p.getNameKey());
        }
        return catalog.province(p.getProvinceCode()).map(UnitCatalog.ProvinceInfo::name).orElse(p.getId());
    }

    /** Mã tỉnh của điểm; rỗng (YAML "null" được Spring đọc thành chuỗi rỗng) -> null. */
    private static String provinceCode(AppProperties.MarinePoint p) {
        return p.getProvinceCode() == null || p.getProvinceCode().isBlank() ? null : p.getProvinceCode();
    }

    private void markSource(boolean ok) {
        recorder.markSource(WeatherDataSource.openMeteoMarine(props.getMarine().getUrl(), Instant.now()), ok);
    }
}
