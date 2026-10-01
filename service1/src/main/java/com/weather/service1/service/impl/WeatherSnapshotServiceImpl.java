package com.weather.service1.service.impl;

import com.weather.service1.cache.GeoCache;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.CacheNames;
import com.weather.service1.constant.MongoCollections;
import com.weather.service1.mapper.RegionWeatherMapper;
import com.weather.service1.mapper.WeatherGridDataMapper;
import com.weather.service1.model.RegionWeatherCurrent;
import com.weather.service1.model.WeatherSnapshot;
import com.weather.service1.model.WeatherSnapshotEntry;
import com.weather.service1.repository.RegionWeatherCurrentRepository;
import com.weather.service1.repository.WeatherGridDataRepository;
import com.weather.service1.service.WeatherSnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Ảnh chụp thời tiết mới nhất: theo vùng (region_weather_current) và theo điểm lưới (weather_grid_data).
 * Đọc qua Hazelcast "weather-current" (TTL 900s) -> MongoDB. Job ghi xong sẽ cập nhật lại cache.
 * Ngoài ảnh chụp chung "snapshot:regions", mỗi vùng còn được ghi theo khóa mã vùng ("01", "20333"...) như quy ước
 * của hazelcast-service để service khác đọc được. Ảnh chụp lưới giữ app.weather.grid-cache-ttl, chỉ đọc bản ghi trong
 * app.weather.grid-lookback.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WeatherSnapshotServiceImpl implements WeatherSnapshotService {

    static final String KEY_REGIONS = "snapshot:regions";
    static final String KEY_GRID = "snapshot:grid";

    private final RegionWeatherCurrentRepository regionRepository;
    private final WeatherGridDataRepository gridDataRepository;
    private final GeoCache cache;
    private final AppProperties props;
    private final RegionWeatherMapper regionWeatherMapper;
    private final WeatherGridDataMapper gridDataMapper;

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
        return cache.getJson(CacheNames.WEATHER_CURRENT, KEY_GRID, WeatherSnapshot.class).orElseGet(() -> {
            WeatherSnapshot s = loadGrid();
            if (!s.values().isEmpty()) {
                cache.putJson(CacheNames.WEATHER_CURRENT, KEY_GRID, s, props.getWeather().getGridCacheTtl());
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
        cache.putJson(CacheNames.WEATHER_CURRENT, KEY_GRID, loadGrid(), props.getWeather().getGridCacheTtl());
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
        Map<String, WeatherSnapshotEntry> values = new LinkedHashMap<>();
        Instant since = Instant.now().minus(props.getWeather().getGridLookback());
        try {
            for (WeatherGridDataRepository.LatestPerGrid l : gridDataRepository.findLatestPerGridSince(since)) {
                values.put(String.valueOf(l.gridId()), gridDataMapper.toSnapshotEntry(l.observedAt(), l.metrics()));
            }
        } catch (RuntimeException e) {
            log.warn("Không đọc được {}: {}", MongoCollections.WEATHER_GRID_DATA, e.getMessage());
        }
        return new WeatherSnapshot(values);
    }
}
