package com.weather.service1.repository;

import com.weather.service1.model.WeatherDataSource;

import java.time.Instant;

/** Upsert từng trường trên weather_data_sources (không đụng tới config và các trường do nơi khác quản lý). */
public interface WeatherDataSourceRepositoryCustom {

    /**
     * Tạo bản ghi nếu chưa có ($setOnInsert: name, type, connectionMethod, endpointUrl, coverageArea, createdAt, status,
     * lastSyncAt, updatedAt); đã có thì giữ nguyên.
     */
    void insertIfAbsent(WeatherDataSource source);

    /**
     * Cập nhật trạng thái sau một lượt thu thập ($set updatedAt; thêm lastSyncAt khi synced); chưa có bản ghi thì tạo với thông
     * tin cố định của {@code onInsert} ($setOnInsert name, type, connectionMethod, endpointUrl, coverageArea, createdAt) và
     * {@code status}. status chỉ được đổi khi bản ghi KHÔNG ở trạng thái INACTIVE (nguồn quản trị viên đã tắt giữ nguyên).
     */
    void updateSyncStatus(WeatherDataSource onInsert, String status, boolean synced, Instant now);
}
