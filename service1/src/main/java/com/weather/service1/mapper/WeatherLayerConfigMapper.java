package com.weather.service1.mapper;

import com.weather.service1.dto.response.LayerConfigResponse;
import com.weather.service1.model.WeatherLayerConfig;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Chuyển WeatherLayerConfig (bản ghi weather_layer_configs, kể cả bộ mặc định của
 * {@link com.weather.service1.component.DefaultLayerCatalog}) -> LayerConfigResponse.
 */
@Component
public class WeatherLayerConfigMapper {

    /**
     * Bản ghi DB -> lớp trả về. Giá trị stop luôn đổi sang double (script seed lưu dạng int); thiếu unit / stops (< 2 mốc) /
     * ticks thì lấy từ lớp mặc định cùng khóa {@code def} (có thể null); thiếu sortOrder -> 99.
     */
    public LayerConfigResponse toResponse(WeatherLayerConfig c, LayerConfigResponse def) {
        List<List<Object>> stops = new ArrayList<>();
        for (List<Object> pair : c.getStops() == null ? List.<List<Object>>of() : c.getStops()) {
            if (pair != null && pair.size() == 2) {
                stops.add(List.of(((Number) pair.get(0)).doubleValue(), String.valueOf(pair.get(1))));
            }
        }
        List<Double> ticks = c.getTicks() == null ? List.of() : List.copyOf(c.getTicks());
        return new LayerConfigResponse(c.getId(),
                c.getDisplayName(),
                Optional.ofNullable(c.getUnit()).orElse(def == null ? null : def.unit()),
                c.getMetricField(),
                stops.size() >= 2 ? stops : (def == null ? stops : def.stops()),
                ticks.isEmpty() && def != null ? def.ticks() : ticks,
                c.getSortOrder() == null ? 99 : c.getSortOrder());
    }
}
