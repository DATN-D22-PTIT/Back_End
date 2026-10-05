package com.weather.service2.service.impl;

import com.weather.service2.cache.GeoCache;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.CacheNames;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.model.DailyForecast;
import com.weather.service2.model.DailyForecastSnapshot;
import com.weather.service2.model.HourlyForecast;
import com.weather.service2.model.HourlyForecastSnapshot;
import com.weather.service2.repository.DailyForecastRepository;
import com.weather.service2.repository.HourlyForecastRepository;
import com.weather.service2.service.ForecastSnapshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Dựng và cache ảnh chụp dự báo; gộp các bản trùng thời điểm, giữ issuedAt mới nhất. */
@Service
@RequiredArgsConstructor
public class ForecastSnapshotServiceImpl implements ForecastSnapshotService {

    private final HourlyForecastRepository hourlyRepository;
    private final DailyForecastRepository dailyRepository;
    private final GeoCache cache;
    private final AppProperties props;

    @Override
    public HourlyForecastSnapshot hourly(String regionCode) {
        Optional<HourlyForecastSnapshot> cached =
                cache.getJson(CacheNames.HOURLY_FORECAST, regionCode, HourlyForecastSnapshot.class);
        return cached.orElseGet(() -> loadHourly(regionCode));
    }

    @Override
    public DailyForecastSnapshot daily(String regionCode) {
        Optional<DailyForecastSnapshot> cached =
                cache.getJson(CacheNames.DAILY_FORECAST, regionCode, DailyForecastSnapshot.class);
        return cached.orElseGet(() -> loadDaily(regionCode));
    }

    @Override
    public void refreshHourly(String regionCode) {
        cache.putJson(CacheNames.HOURLY_FORECAST, regionCode, loadHourly(regionCode), props.getForecast().getHourlyCacheTtl());
    }

    @Override
    public void refreshDaily(String regionCode) {
        cache.putJson(CacheNames.DAILY_FORECAST, regionCode, loadDaily(regionCode), props.getForecast().getDailyCacheTtl());
    }

    private HourlyForecastSnapshot loadHourly(String regionCode) {
        List<HourlyForecast> rows =
                hourlyRepository.findByRegionCodeOrderByForecastTimeAscIssuedAtDesc(regionCode);
        Map<Instant, HourlyForecastSnapshot.Entry> byTime = new LinkedHashMap<>();
        Instant generatedAt = null;
        for (HourlyForecast f : rows) {
            if (f.getForecastTime() != null) {
                byTime.putIfAbsent(f.getForecastTime(), new HourlyForecastSnapshot.Entry(f.getForecastTime(), f.getMetrics()));
            }
            if (f.getIssuedAt() != null && (generatedAt == null || f.getIssuedAt().isAfter(generatedAt))) {
                generatedAt = f.getIssuedAt();
            }
        }
        HourlyForecastSnapshot snap = new HourlyForecastSnapshot(regionCode, props.getForecast().getTimezone(),
                generatedAt == null ? Instant.now() : generatedAt, ForecastSources.OPEN_METEO,
                new ArrayList<>(byTime.values()));
        cache.putJson(CacheNames.HOURLY_FORECAST, regionCode, snap, props.getForecast().getHourlyCacheTtl());
        return snap;
    }

    private DailyForecastSnapshot loadDaily(String regionCode) {
        List<DailyForecast> rows =
                dailyRepository.findByRegionCodeOrderByForecastDateAscIssuedAtDesc(regionCode);
        Map<String, DailyForecastSnapshot.Entry> byDate = new LinkedHashMap<>();
        Instant generatedAt = null;
        for (DailyForecast f : rows) {
            if (f.getForecastDate() != null) {
                byDate.putIfAbsent(f.getForecastDate(), new DailyForecastSnapshot.Entry(f.getForecastDate(), f.getMetrics()));
            }
            if (f.getIssuedAt() != null && (generatedAt == null || f.getIssuedAt().isAfter(generatedAt))) {
                generatedAt = f.getIssuedAt();
            }
        }
        DailyForecastSnapshot snap = new DailyForecastSnapshot(regionCode,
                generatedAt == null ? Instant.now() : generatedAt, ForecastSources.OPEN_METEO,
                new ArrayList<>(byDate.values()));
        cache.putJson(CacheNames.DAILY_FORECAST, regionCode, snap, props.getForecast().getDailyCacheTtl());
        return snap;
    }
}
