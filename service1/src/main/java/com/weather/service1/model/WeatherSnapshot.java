package com.weather.service1.model;

import java.util.Map;

/**
 * Ảnh chụp thời tiết mới nhất: mã vùng / gridId -> bản ghi thời tiết (không phải @Document). Là giá trị JSON của khóa
 * "snapshot:regions" / "snapshot:grid" trên Hazelcast weather-current; đọc từ region_weather_current / weather_grid_data.
 */
public record WeatherSnapshot(Map<String, WeatherSnapshotEntry> values) {

    public WeatherSnapshot {
        values = values == null ? Map.of() : values;
    }
}
