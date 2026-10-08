package com.weather.service2.model;

import java.time.Instant;
import java.util.List;

/**
 * Ảnh chụp dự báo giờ để cache Hazelcast (không chứa text đã dịch, dựng response theo Accept-Language sau).
 * metricsVersion: phiên bản bộ chỉ số thấp nhất trong các mốc (constant/MetricsSchema; null = có mốc phiên bản 1 hoặc rỗng).
 */
public record HourlyForecastSnapshot(
        String locationId,
        String timezone,
        Instant generatedAt,
        String source,
        List<Entry> items,
        Integer metricsVersion) {

    public record Entry(Instant time, WeatherMetrics metrics) {
    }
}
