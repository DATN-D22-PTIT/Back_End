package com.weather.service1.model;

import java.time.Instant;
import java.util.List;

/**
 * Chuỗi chất lượng không khí theo giờ của một tỉnh lấy từ Open-Meteo Air Quality API (không phải @Document): giá trị JSON của
 * khóa "&lt;mã tỉnh&gt;" trên Hazelcast air-quality (TTL app.air-quality.stale-ttl). fetchedAt = lúc service1 lấy; còn mới khi
 * chưa quá app.air-quality.cache-ttl. points sắp theo giờ, bỏ các giờ không có dữ liệu.
 */
public record AirQualitySeries(String regionCode, Instant fetchedAt, List<AirQualityPoint> points) {

    public AirQualitySeries {
        points = points == null ? List.of() : points;
    }
}
