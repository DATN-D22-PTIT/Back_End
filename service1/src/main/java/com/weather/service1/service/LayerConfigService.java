package com.weather.service1.service;

import com.weather.service1.dto.response.LayerConfigResponse;

import java.util.List;
import java.util.Optional;

/**
 * Cấu hình lớp thời tiết trên bản đồ (weather_layer_configs), có bộ mặc định
 * ({@link com.weather.service1.component.DefaultLayerCatalog}) khi DB trống hoặc lỗi.
 */
public interface LayerConfigService {

    /** Các lớp đang bật, sắp theo sortOrder. Lớp mặc định nào không có trong DB thì bổ sung từ bộ mặc định. */
    List<LayerConfigResponse> layers();

    /**
     * Lớp đang bật theo khóa (temp|cloud|wind|rain|humidity|pressure|visibility|uv|dewPoint|gusts|thunder|feelsLike...; không
     * phân biệt hoa thường, kết quả mang khóa gốc), cùng tập với {@link #layers()}: lớp đang bật trong DB, lớp mặc định chưa có
     * trong DB (DB lỗi: bộ mặc định). Khóa lạ hoặc lớp có trong DB nhưng active = false -> empty.
     */
    Optional<LayerConfigResponse> layer(String key);
}
