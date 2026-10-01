package com.weather.service1.repository;

import com.weather.service1.model.WeatherLayerConfig;
import com.weather.service1.repository.support.BulkResult;

import java.util.List;

/** Ghi hàng loạt weather_layer_configs. */
public interface WeatherLayerConfigRepositoryCustom {

    /**
     * Chỉ thêm lớp còn thiếu ($setOnInsert, upsert theo _id): không ghi đè cấu hình quản trị viên đã sửa.
     * Bulk không thứ tự, bản ghi lỗi chỉ được ghi nhận.
     */
    BulkResult insertMissing(List<WeatherLayerConfig> configs);
}
