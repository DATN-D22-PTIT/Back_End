package com.weather.service1.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Cảnh báo đã đánh giá của 34 tỉnh (không phải @Document): mã tỉnh -> cảnh báo (chưa dịch); issuedAt = lượt phát hành
 * mới nhất trong các tỉnh (null khi hourly_forecasts chưa có dữ liệu). Là giá trị JSON của khóa "snapshot:all" trên
 * Hazelcast advisories.
 */
public record AdvisorySnapshot(Instant issuedAt, Map<String, List<Advisory>> regions) {

    public AdvisorySnapshot {
        regions = regions == null ? Map.of() : regions;
    }
}
