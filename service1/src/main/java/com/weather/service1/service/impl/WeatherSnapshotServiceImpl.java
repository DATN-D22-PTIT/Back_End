package com.weather.service1.service.impl;

import com.weather.service1.cache.GeoCache;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.CacheNames;
import com.weather.service1.constant.MongoCollections;
import com.weather.service1.mapper.RegionWeatherMapper;
import com.weather.service1.mapper.WeatherGridDataMapper;
import com.weather.service1.mapper.WeatherGridForecastMapper;
import com.weather.service1.model.RegionWeatherCurrent;
import com.weather.service1.model.WeatherGridForecast;
import com.weather.service1.model.WeatherSnapshot;
import com.weather.service1.model.WeatherSnapshotEntry;
import com.weather.service1.repository.RegionWeatherCurrentRepository;
import com.weather.service1.repository.WeatherGridDataRepository;
import com.weather.service1.repository.WeatherGridForecastRepository;
import com.weather.service1.service.WeatherSnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ảnh chụp thời tiết: theo vùng (region_weather_current), theo điểm lưới giờ hiện tại (weather_grid_forecast, thiếu thì
 * weather_grid_data) và dự báo theo giờ (weather_grid_forecast). Đọc qua Hazelcast "weather-current" -> MongoDB. Ngoài ảnh chụp
 * chung "snapshot:regions", mỗi vùng còn được ghi theo khóa mã vùng ("01", "20333"...) như quy ước của hazelcast-service để
 * service khác đọc được. Ảnh chụp lưới / dự báo giữ app.weather.grid-cache-ttl (ảnh chụp lưới hết hạn sớm hơn khi sang giờ mới),
 * weather_grid_data chỉ đọc bản ghi trong app.weather.grid-lookback.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeatherSnapshotServiceImpl implements WeatherSnapshotService {

    static final String KEY_REGIONS = "snapshot:regions";
    static final String KEY_GRID = "snapshot:grid";
    static final String KEY_FORECAST = "snapshot:forecast:";

    private final RegionWeatherCurrentRepository regionRepository;
    private final WeatherGridDataRepository gridDataRepository;
    private final WeatherGridForecastRepository forecastRepository;
    private final GeoCache cache;
    private final AppProperties props;
    private final RegionWeatherMapper regionWeatherMapper;
    private final WeatherGridDataMapper gridDataMapper;
    private final WeatherGridForecastMapper forecastMapper;

    @Override
    public WeatherSnapshot regions() {
        return cache.getJson(CacheNames.WEATHER_CURRENT, KEY_REGIONS, WeatherSnapshot.class).orElseGet(() -> {
            WeatherSnapshot s = loadRegions();
            if (!s.values().isEmpty()) {
                publishRegions(s);
            }
            return s;
        });
    }

    @Override
    public WeatherSnapshot grid() {
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);
        return cache.getJson(CacheNames.WEATHER_CURRENT, KEY_GRID, WeatherSnapshot.class)
                // Ảnh chụp của giờ trước (cache chưa hết hạn ngay lúc sang giờ) không dùng nữa.
                .filter(s -> s.issuedAt() == null || !s.values().values().stream().allMatch(e -> e.observedAt().isBefore(hour)))
                .orElseGet(() -> {
                    WeatherSnapshot s = loadGrid();
                    if (!s.values().isEmpty()) {
                        cache.putJson(CacheNames.WEATHER_CURRENT, KEY_GRID, s, gridTtl());
                    }
                    return s;
                });
    }

    @Override
    public WeatherSnapshot forecast(Instant hour) {
        Instant h = hour.truncatedTo(ChronoUnit.HOURS);
        String key = KEY_FORECAST + h.getEpochSecond();
        return cache.getJson(CacheNames.WEATHER_CURRENT, key, WeatherSnapshot.class).orElseGet(() -> {
            WeatherSnapshot s = loadForecast(h);
            if (!s.values().isEmpty()) {
                cache.putJson(CacheNames.WEATHER_CURRENT, key, s, props.getWeather().getGridCacheTtl());
            }
            return s;
        });
    }

    @Override
    public void refreshRegions() {
        publishRegions(loadRegions());
    }

    private void publishRegions(WeatherSnapshot s) {
        cache.putJson(CacheNames.WEATHER_CURRENT, KEY_REGIONS, s, null);
        s.values().forEach((code, entry) -> cache.putJson(CacheNames.WEATHER_CURRENT, code, entry, null));
    }

    @Override
    public void refreshGrid() {
        cache.putJson(CacheNames.WEATHER_CURRENT, KEY_GRID, loadGrid(), gridTtl());
    }

    @Override
    public void refreshForecast(Collection<Instant> hours) {
        for (Instant hour : hours) {
            Instant h = hour.truncatedTo(ChronoUnit.HOURS);
            WeatherSnapshot s = loadForecast(h);
            if (!s.values().isEmpty()) {
                cache.putJson(CacheNames.WEATHER_CURRENT, KEY_FORECAST + h.getEpochSecond(), s, props.getWeather().getGridCacheTtl());
            }
        }
    }

    WeatherSnapshot loadRegions() {
        Map<String, WeatherSnapshotEntry> values = new LinkedHashMap<>();
        try {
            for (RegionWeatherCurrent r : regionRepository.findAll()) {
                if (r.getObservedAt() != null) {
                    values.put(String.valueOf(r.getId()), regionWeatherMapper.toSnapshotEntry(r));
                }
            }
        } catch (RuntimeException e) {
            log.warn("Không đọc được {}: {}", MongoCollections.REGION_WEATHER_CURRENT, e.getMessage());
        }
        return new WeatherSnapshot(values);
    }

    @Override
    public WeatherSnapshot loadGrid() {
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);
        Map<String, WeatherSnapshotEntry> values = new LinkedHashMap<>();
        Instant issuedAt = null;
        try {
            for (WeatherGridForecast f : forecastRepository.findAllAtTime(hour)) {
                if (WeatherGridForecast.KIND_GRID.equals(f.getKind()) && f.getMetrics() != null) {
                    values.put(f.getPointId(), forecastMapper.toSnapshotEntry(f));
                    issuedAt = max(issuedAt, f.getIssuedAt());
                }
            }
        } catch (RuntimeException e) {
            log.warn("Không đọc được {}: {}", MongoCollections.WEATHER_GRID_FORECAST, e.getMessage());
        }
        Instant since = Instant.now().minus(props.getWeather().getGridLookback());
        try {
            for (WeatherGridDataRepository.LatestPerGrid l : gridDataRepository.findLatestPerGridSince(since)) {
                values.putIfAbsent(String.valueOf(l.gridId()), gridDataMapper.toSnapshotEntry(l.observedAt(), l.metrics()));
            }
        } catch (RuntimeException e) {
            log.warn("Không đọc được {}: {}", MongoCollections.WEATHER_GRID_DATA, e.getMessage());
        }
        return new WeatherSnapshot(values, issuedAt);
    }

    private WeatherSnapshot loadForecast(Instant hour) {
        Map<String, WeatherSnapshotEntry> values = new LinkedHashMap<>();
        Instant issuedAt = null;
        try {
            for (WeatherGridForecast f : forecastRepository.findAllAtTime(hour)) {
                if (f.getMetrics() != null) {
                    values.put(f.getPointId(), forecastMapper.toSnapshotEntry(f));
                    issuedAt = max(issuedAt, f.getIssuedAt());
                }
            }
        } catch (RuntimeException e) {
            log.warn("Không đọc được {}: {}", MongoCollections.WEATHER_GRID_FORECAST, e.getMessage());
        }
        return new WeatherSnapshot(values, issuedAt);
    }

    /** TTL ảnh chụp lưới giờ hiện tại: tới hết giờ (tối thiểu 1 giây), không quá app.weather.grid-cache-ttl. */
    private Duration gridTtl() {
        Instant now = Instant.now();
        Duration untilNextHour = Duration.between(now, now.truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS));
        Duration ttl = props.getWeather().getGridCacheTtl();
        Duration d = untilNextHour.compareTo(ttl) < 0 ? untilNextHour : ttl;
        return d.compareTo(Duration.ofSeconds(1)) < 0 ? Duration.ofSeconds(1) : d;
    }

    private static Instant max(Instant a, Instant b) {
        if (a == null) {
            return b;
        }
        return b != null && b.isAfter(a) ? b : a;
    }
}
