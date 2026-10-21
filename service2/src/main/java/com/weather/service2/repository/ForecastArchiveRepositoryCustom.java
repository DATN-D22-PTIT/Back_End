package com.weather.service2.repository;

import com.weather.service2.model.ForecastArchive;

public interface ForecastArchiveRepositoryCustom {

    /**
     * Upsert idempotent theo khóa unique (regionCode, issuedAt): ghi lại cùng lượt phát hành chỉ thay chuỗi, không tạo bản
     * trùng; createdAt chỉ đặt khi thêm mới.
     */
    void upsert(ForecastArchive archive);
}
