package com.weather.service1.model;

import java.time.Instant;
import java.util.List;

/**
 * Chuỗi dự báo theo giờ của một tỉnh lấy từ service2 (không phải @Document): giá trị JSON của khóa "series:&lt;mã tỉnh&gt;" trên
 * Hazelcast advisories (TTL app.advisory.forecast-service.series-ttl). issuedAt = generatedAt của service2, fetchedAt = lúc
 * service1 lấy, stale = service2 báo meta.stale (Open-Meteo lỗi, trả bản cũ).
 */
public record ForecastSeries(String regionCode, Instant issuedAt, Instant fetchedAt, boolean stale, List<ForecastPoint> points) {

    public ForecastSeries {
        points = points == null ? List.of() : points;
    }
}
