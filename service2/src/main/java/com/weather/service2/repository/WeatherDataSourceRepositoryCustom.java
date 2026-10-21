package com.weather.service2.repository;

import com.weather.service2.model.WeatherDataSource;

import java.time.Instant;
import java.util.Optional;

/** Cập nhật từng trường trên weather_data_sources (không đụng tới config và các trường do nơi khác quản lý). */
public interface WeatherDataSourceRepositoryCustom {

    /**
     * Cập nhật trạng thái sau một lượt thu thập: nguồn đang khác INACTIVE thì $set status, updatedAt (+ lastSyncAt khi
     * {@code synced}); nguồn đang INACTIVE (quản trị viên tắt) thì GIỮ NGUYÊN trạng thái, chỉ cập nhật lastSyncAt khi
     * {@code synced}; chưa có bản ghi thì tạo với thông tin cố định của {@code onInsert} ($setOnInsert name, type,
     * connectionMethod, endpointUrl, coverageArea, createdAt, status, updatedAt).
     */
    void updateSyncStatus(WeatherDataSource onInsert, String status, boolean synced, Instant now);

    /** Trạng thái hiện tại của nguồn (projection); rỗng nếu chưa có bản ghi hoặc thiếu trường status. */
    Optional<String> findStatus(String id);
}
