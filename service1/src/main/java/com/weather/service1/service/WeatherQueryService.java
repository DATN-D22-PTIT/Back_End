package com.weather.service1.service;

import com.weather.service1.dto.response.AllValuesResponse;
import com.weather.service1.dto.response.LayerValuesResponse;
import com.weather.service1.model.WeatherSnapshotEntry;

import java.time.Instant;
import java.util.Optional;

/**
 * Đọc thời tiết cho bản đồ (không bao giờ gọi Open-Meteo trong luồng request): cấp tỉnh từ region_weather_current,
 * cấp xã từ điểm lưới gần tâm xã nhất (weather_grid_data mới nhất).
 */
public interface WeatherQueryService {

    /**
     * Giá trị lớp theo cấp province|commune (commune cần provinceCode). Khóa lớp hợp lệ là các lớp của
     * {@link LayerConfigService#layer(String)} (temp|cloud|wind|rain và lớp thêm trong DB, chỉ khi đang bật); khóa lạ hoặc
     * lớp đang tắt -> 400 weather.layer.invalid.
     */
    LayerValuesResponse layer(String layerKey, String level, String provinceCode);

    /** Toàn bộ chỉ số hiện tại của 34 tỉnh (chỉ hỗ trợ level = province). */
    AllValuesResponse all(String level);

    /** Thời tiết tại một xã (điểm lưới gần nhất), không có thì theo đặc khu / tỉnh. */
    Optional<WeatherSnapshotEntry> forUnit(String communeCode, String provinceCode);

    /** Dữ liệu cũ hơn app.weather.stale-after (hoặc chưa có) thì coi là stale. */
    boolean isStale(Instant observedAt);
}
