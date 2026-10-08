package com.weather.service1.service.impl;

import com.weather.service1.component.DefaultLayerCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.dto.response.LayerConfigResponse;
import com.weather.service1.mapper.WeatherLayerConfigMapper;
import com.weather.service1.model.WeatherLayerConfig;
import com.weather.service1.repository.WeatherLayerConfigRepository;
import com.weather.service1.service.LayerConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Đọc weather_layer_configs từ MongoDB, cache trong bộ nhớ app.map.layer-config-ttl (mặc định 5 phút);
 * DB trống hoặc lỗi thì dùng {@link DefaultLayerCatalog}. Lớp có trong DB nhưng active = false bị ẩn ở cả
 * /map/config lẫn /map/weather (kể cả lớp mặc định).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LayerConfigServiceImpl implements LayerConfigService {

    private final WeatherLayerConfigRepository layerConfigRepository;
    private final WeatherLayerConfigMapper layerConfigMapper;
    private final DefaultLayerCatalog defaults;
    private final AppProperties props;
    private volatile List<LayerConfigResponse> cached;
    private volatile long cachedAt;

    @Override
    public List<LayerConfigResponse> layers() {
        List<LayerConfigResponse> current = cached;
        if (current != null && System.currentTimeMillis() - cachedAt < props.getMap().getLayerConfigTtl().toMillis()) {
            return current;
        }
        List<LayerConfigResponse> loaded = load();
        cached = loaded;
        cachedAt = System.currentTimeMillis();
        return loaded;
    }

    @Override
    public Optional<LayerConfigResponse> layer(String key) {
        // layers() đã gồm lớp đang bật trong DB + lớp mặc định chưa có trong DB (DB lỗi: cả bộ mặc định),
        // nên lớp mặc định bị quản trị viên tắt (active = false) không còn được trả về.
        // Khóa không phân biệt hoa thường (dewPoint = dewpoint), trả lớp với khóa gốc.
        return key == null ? Optional.empty() : layers().stream().filter(l -> l.key().equalsIgnoreCase(key.trim())).findFirst();
    }

    private List<LayerConfigResponse> load() {
        try {
            List<LayerConfigResponse> result = new ArrayList<>();
            List<String> seen = new ArrayList<>();
            for (WeatherLayerConfig c : layerConfigRepository.findAll()) {
                String key = c.getId();
                seen.add(key);
                if (!Boolean.TRUE.equals(c.getActive())) {
                    continue;
                }
                result.add(layerConfigMapper.toResponse(c, defaults.layer(key).orElse(null)));
            }
            defaults.layers().stream().filter(l -> !seen.contains(l.key())).forEach(result::add);
            result.sort((a, b) -> Integer.compare(a.sortOrder(), b.sortOrder()));
            return List.copyOf(result);
        } catch (RuntimeException e) {
            log.warn("Không đọc được weather_layer_configs, dùng cấu hình mặc định: {}", e.getMessage());
            return defaults.layers();
        }
    }
}
