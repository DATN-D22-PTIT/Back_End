package com.weather.service2.service.impl;

import com.weather.service2.cache.GeoCache;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.CacheNames;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.constant.MetricsSchema;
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

/**
 * Dựng và cache ảnh chụp dự báo; gộp các bản trùng thời điểm, giữ issuedAt mới nhất. Khóa cache = CacheNames.SNAPSHOT_KEY_PREFIX
 * + mã vùng. Chỉ đọc dự báo của nguồn Open-Meteo (sourceType EXTERNAL_API, sourceCode OPEN_METEO) vì ảnh chụp gắn nhãn
 * source = OPEN_METEO: dự báo của nguồn khác (vd. model AI ghi sau này) không bị trộn hay gắn nhầm nhãn.
 */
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
                cache.getJson(CacheNames.HOURLY_FORECAST, key(regionCode), HourlyForecastSnapshot.class);
        return cached.orElseGet(() -> loadHourly(regionCode));
    }

    @Override
    public DailyForecastSnapshot daily(String regionCode) {
        Optional<DailyForecastSnapshot> cached =
                cache.getJson(CacheNames.DAILY_FORECAST, key(regionCode), DailyForecastSnapshot.class);
        return cached.orElseGet(() -> loadDaily(regionCode));
    }

    @Override
    public void refreshHourly(String regionCode) {
        loadHourly(regionCode);
    }

    @Override
    public void refreshDaily(String regionCode) {
        loadDaily(regionCode);
    }

    private HourlyForecastSnapshot loadHourly(String regionCode) {
        List<HourlyForecast> rows =
                hourlyRepository.findByRegionCodeAndSourceTypeAndSourceCodeOrderByForecastTimeAscIssuedAtDesc(
                        regionCode, ForecastSources.EXTERNAL_API, ForecastSources.OPEN_METEO);
        Map<Instant, HourlyForecastSnapshot.Entry> byTime = new LinkedHashMap<>();
        Instant generatedAt = null;
        boolean allCurrent = !rows.isEmpty();
        for (HourlyForecast f : rows) {
            if (f.getForecastTime() != null && !byTime.containsKey(f.getForecastTime())) {
                byTime.put(f.getForecastTime(), new HourlyForecastSnapshot.Entry(f.getForecastTime(), f.getMetrics()));
                allCurrent &= MetricsSchema.isCurrent(f.getMetricsVersion());
            }
            if (f.getIssuedAt() != null && (generatedAt == null || f.getIssuedAt().isAfter(generatedAt))) {
                generatedAt = f.getIssuedAt();
            }
        }
        HourlyForecastSnapshot snap = new HourlyForecastSnapshot(regionCode, props.getForecast().getTimezone(),
                generatedAt == null ? Instant.now() : generatedAt, ForecastSources.OPEN_METEO,
                new ArrayList<>(byTime.values()), allCurrent ? MetricsSchema.CURRENT_VERSION : null);
        cache.putJson(CacheNames.HOURLY_FORECAST, key(regionCode), snap, props.getForecast().getHourlyCacheTtl());
        return snap;
    }

    private DailyForecastSnapshot loadDaily(String regionCode) {
        List<DailyForecast> rows =
                dailyRepository.findByRegionCodeAndSourceTypeAndSourceCodeOrderByForecastDateAscIssuedAtDesc(
                        regionCode, ForecastSources.EXTERNAL_API, ForecastSources.OPEN_METEO);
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
        cache.putJson(CacheNames.DAILY_FORECAST, key(regionCode), snap, props.getForecast().getDailyCacheTtl());
        return snap;
    }

    /** Khóa cache có tiền tố phiên bản ảnh chụp: bản hình dạng cũ trên cụm không bao giờ bị đọc. */
    private static String key(String regionCode) {
        return CacheNames.SNAPSHOT_KEY_PREFIX + regionCode;
    }
}
