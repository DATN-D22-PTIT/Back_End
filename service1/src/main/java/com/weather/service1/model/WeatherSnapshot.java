package com.weather.service1.model;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.time.Instant;
import java.util.Map;

/**
 * Ảnh chụp thời tiết: mã vùng / gridId -> bản ghi thời tiết (không phải @Document). Là giá trị JSON của khóa
 * "snapshot:regions" / "snapshot:grid" / "snapshot:forecast:&lt;epoch giây&gt;" trên Hazelcast weather-current; đọc từ
 * region_weather_current / weather_grid_forecast / weather_grid_data. issuedAt = lượt phát hành của dự báo (null với số liệu
 * hiện tại của job tỉnh / weather_grid_data).
 */
public record WeatherSnapshot(Map<String, WeatherSnapshotEntry> values, Instant issuedAt) {

    @JsonCreator
    public WeatherSnapshot {
        values = values == null ? Map.of() : values;
    }

    public WeatherSnapshot(Map<String, WeatherSnapshotEntry> values) {
        this(values, null);
    }
}
