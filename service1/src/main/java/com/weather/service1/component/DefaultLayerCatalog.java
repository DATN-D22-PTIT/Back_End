package com.weather.service1.component;

import com.weather.service1.constant.WeatherLayers;
import com.weather.service1.dto.response.LayerConfigResponse;
import com.weather.service1.mapper.WeatherLayerConfigMapper;
import com.weather.service1.model.WeatherLayerConfig;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Bộ lớp thời tiết mặc định (thang màu trùng với database/mongodb/03_seed_weather_db.js): seeder thêm vào
 * weather_layer_configs khi còn thiếu, LayerConfigService dùng khi DB trống, lỗi hoặc thiếu lớp mặc định.
 * displayName là dữ liệu seed (tên hiển thị được dịch qua khóa map.layer.&lt;key&gt;.label).
 */
@Component
public class DefaultLayerCatalog {

    private final List<LayerConfigResponse> layers;

    public DefaultLayerCatalog(WeatherLayerConfigMapper layerConfigMapper) {
        this.layers = models(null).stream().map(m -> layerConfigMapper.toResponse(m, null)).toList();
    }

    /** Bản ghi mặc định (active = true) để seed; mỗi lần gọi tạo bản ghi mới. */
    public List<WeatherLayerConfig> models(Instant updatedAt) {
        return List.of(
                layer(WeatherLayers.TEMP, "Nhiệt độ", "°C", "temp",
                        stops(-10, "#3b82f6", 0, "#22d3ee", 15, "#4ade80", 25, "#facc15", 32, "#f97316", 45, "#dc2626"),
                        List.of(-10.0, 0.0, 15.0, 30.0, 45.0), 1, updatedAt),
                layer(WeatherLayers.CLOUD, "Mây", "%", "cloudCover",
                        stops(0, "#e0f2fe", 40, "#a5b4c8", 100, "#475569"),
                        List.of(0.0, 25.0, 50.0, 75.0, 100.0), 2, updatedAt),
                layer(WeatherLayers.WIND, "Gió", "km/h", "windSpeed",
                        stops(0, "#d1fae5", 10, "#34d399", 20, "#0ea5e9", 30, "#6366f1", 50, "#a21caf"),
                        List.of(0.0, 10.0, 20.0, 30.0, 50.0), 3, updatedAt),
                layer(WeatherLayers.RAIN, "Mưa", "mm", "precipitation",
                        stops(0, "#eef2f7", 1, "#bae6fd", 5, "#38bdf8", 15, "#2563eb", 30, "#7c3aed", 50, "#be185d"),
                        List.of(0.0, 5.0, 15.0, 30.0, 50.0), 4, updatedAt));
    }

    /** Các lớp mặc định theo sortOrder. */
    public List<LayerConfigResponse> layers() {
        return layers;
    }

    public Optional<LayerConfigResponse> layer(String key) {
        return layers.stream().filter(l -> l.key().equals(key)).findFirst();
    }

    private static WeatherLayerConfig layer(String key, String displayName, String unit, String metricField,
                                            List<List<Object>> stops, List<Double> ticks, int sortOrder, Instant updatedAt) {
        return WeatherLayerConfig.builder()
                .id(key)
                .displayName(displayName)
                .metricField(metricField)
                .unit(unit)
                .stops(stops)
                .ticks(ticks)
                .sortOrder(sortOrder)
                .active(true)
                .updatedAt(updatedAt)
                .build();
    }

    /** [giá trị, màu, giá trị, màu, ...] -> [[giá trị (double), "#rrggbb"], ...]. */
    private static List<List<Object>> stops(Object... values) {
        List<List<Object>> out = new ArrayList<>();
        for (int i = 0; i < values.length; i += 2) {
            out.add(List.of(((Number) values[i]).doubleValue(), values[i + 1]));
        }
        return List.copyOf(out);
    }
}
