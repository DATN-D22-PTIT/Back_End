package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.simulation.component.RegionLookup;
import com.weather.simulation.component.SimulationRules;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.MetricKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.dto.response.BaselineRegionResponse;
import com.weather.simulation.mapper.MetricsMapper;
import com.weather.simulation.model.AdministrativeBoundary;
import com.weather.simulation.model.BaselinePoint;
import com.weather.simulation.model.ForecastArchive;
import com.weather.simulation.model.HourlyForecast;
import com.weather.simulation.model.MetricValues;
import com.weather.simulation.model.ObservedWeatherHistory;
import com.weather.simulation.repository.ForecastArchiveRepository;
import com.weather.simulation.repository.HourlyForecastRepository;
import com.weather.simulation.repository.ObservedWeatherHistoryRepository;
import com.weather.simulation.service.BaselineService;
import com.weather.simulation.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class BaselineServiceImpl implements BaselineService {

    private final AppProperties props;
    private final SimulationRules rules;
    private final RegionLookup regions;
    private final HourlyForecastRepository hourlyRepository;
    private final ForecastArchiveRepository archiveRepository;
    private final ObservedWeatherHistoryRepository observedRepository;
    private final MetricsMapper metricsMapper;

    @Override
    public List<BaselineRegionResponse> getBaseline(List<String> regionCodes, Instant start, Integer hours) {
        List<String> codes = regionCodes == null ? List.of()
                : new ArrayList<>(new LinkedHashSet<>(regionCodes.stream().filter(c -> c != null && !c.isBlank())
                .map(String::trim).toList()));
        rules.checkRegionCount(codes);
        Map<String, AdministrativeBoundary> provinces = regions.provinces();
        for (String code : codes) {
            if (!provinces.containsKey(code)) {
                throw AppException.badRequest(MessageKeys.REGION_UNKNOWN, code);
            }
        }
        SimulationRules.Period period = rules.period(start == null ? Instant.now() : start,
                hours == null ? props.getSimulation().getDefaultHours() : hours);
        Map<String, List<BaselinePoint>> baseline = loadBaseline(codes, period.start(), period.hours());
        return codes.stream()
                .map(code -> metricsMapper.toBaselineRegion(code, provinces.get(code).getName(), baseline.get(code)))
                .toList();
    }

    @Override
    public Map<String, List<BaselinePoint>> loadBaseline(Collection<String> regionCodes, Instant start, int hours) {
        Instant from = TimeUtils.hourFloor(start);
        Instant to = TimeUtils.plusHours(from, hours);
        List<Instant> times = TimeUtils.hourly(from, hours);
        Set<String> codes = new LinkedHashSet<>(regionCodes);
        Map<String, Map<Instant, BaselinePoint>> found = new HashMap<>();
        codes.forEach(c -> found.put(c, new HashMap<>()));

        // 1. Lượt phát hành mới nhất trong hourly_forecasts (đã sắp issuedAt giảm dần trong mỗi mốc).
        AppProperties.Baseline cfg = props.getSimulation().getBaseline();
        for (HourlyForecast f : hourlyRepository.findRange(codes, from, to, cfg.getForecastSourceType(),
                cfg.getForecastSourceCode())) {
            Map<Instant, BaselinePoint> byTime = found.get(f.getRegionCode());
            if (byTime != null && f.getForecastTime() != null) {
                Instant t = TimeUtils.hourFloor(f.getForecastTime());
                byTime.putIfAbsent(t, new BaselinePoint(t, SimulationStatuses.SOURCE_FORECAST,
                        f.getMetrics() == null ? MetricValues.EMPTY : f.getMetrics()));
            }
        }

        // 2. forecast_archive: bản mới nhất có mốc giờ còn thiếu.
        if (isMissing(found, times)) {
            List<ForecastArchive> archives = archiveRepository.findCandidates(codes, from, to, cfg.getArchiveMaxLeadHours());
            for (ForecastArchive a : archives) {
                Map<Instant, BaselinePoint> byTime = found.get(a.getRegionCode());
                if (byTime == null) {
                    continue;
                }
                for (Instant t : times) {
                    if (!byTime.containsKey(t) && a.covers(t)) {
                        MetricValues m = fromArchive(a, t);
                        if (!m.allNull()) {
                            byTime.put(t, new BaselinePoint(t, SimulationStatuses.SOURCE_FORECAST_ARCHIVE, m));
                        }
                    }
                }
            }
        }

        // 3. Quan trắc theo giờ.
        if (isMissing(found, times)) {
            addObserved(found, codes, from, to);
        }
        return toSeries(found, codes, times);
    }

    @Override
    public Map<String, List<BaselinePoint>> loadObserved(Collection<String> regionCodes, Instant start, int hours) {
        Instant from = TimeUtils.hourFloor(start);
        Set<String> codes = new LinkedHashSet<>(regionCodes);
        Map<String, Map<Instant, BaselinePoint>> found = new HashMap<>();
        codes.forEach(c -> found.put(c, new HashMap<>()));
        addObserved(found, codes, from, TimeUtils.plusHours(from, hours));
        return toSeries(found, codes, TimeUtils.hourly(from, hours));
    }

    /** Thêm quan trắc HOURLY trong [from, to) cho các mốc giờ chưa có. */
    private void addObserved(Map<String, Map<Instant, BaselinePoint>> found, Set<String> codes, Instant from, Instant to) {
        for (ObservedWeatherHistory o : observedRepository.findHourly(codes, from, to)) {
            if (o.getMeta() == null || o.getObservedAt() == null) {
                continue;
            }
            Map<Instant, BaselinePoint> byTime = found.get(o.getMeta().getRegionCode());
            if (byTime != null) {
                Instant t = TimeUtils.hourFloor(o.getObservedAt());
                byTime.putIfAbsent(t, new BaselinePoint(t, SimulationStatuses.SOURCE_OBSERVED,
                        o.getMetrics() == null ? MetricValues.EMPTY : o.getMetrics()));
            }
        }
    }

    /** Đủ mọi mốc giờ cho từng tỉnh; mốc không có số liệu là điểm rỗng. */
    private Map<String, List<BaselinePoint>> toSeries(Map<String, Map<Instant, BaselinePoint>> found, Set<String> codes,
                                                      List<Instant> times) {
        Map<String, List<BaselinePoint>> out = new LinkedHashMap<>();
        for (String code : codes) {
            Map<Instant, BaselinePoint> byTime = found.get(code);
            List<BaselinePoint> series = new ArrayList<>(times.size());
            for (Instant t : times) {
                BaselinePoint p = byTime.get(t);
                series.add(p != null ? p : metricsMapper.emptyPoint(t));
            }
            out.put(code, series);
        }
        return out;
    }

    private static boolean isMissing(Map<String, Map<Instant, BaselinePoint>> found, List<Instant> times) {
        return found.values().stream().anyMatch(byTime -> byTime.size() < times.size());
    }

    private static MetricValues fromArchive(ForecastArchive a, Instant t) {
        return new MetricValues(a.valueAt(MetricKeys.TEMP, t), a.valueAt(MetricKeys.HUMIDITY, t),
                a.valueAt(MetricKeys.PRECIPITATION, t), a.valueAt(MetricKeys.WIND_SPEED, t),
                a.valueAt(MetricKeys.WIND_DIRECTION, t), a.valueAt(MetricKeys.PRESSURE, t),
                a.valueAt(MetricKeys.CLOUD_COVER, t));
    }
}
