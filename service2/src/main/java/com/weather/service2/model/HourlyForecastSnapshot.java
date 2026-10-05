package com.weather.service2.model;

import java.time.Instant;
import java.util.List;

/** Ảnh chụp dự báo giờ để cache Hazelcast (không chứa text đã dịch, dựng response theo Accept-Language sau). */
public record HourlyForecastSnapshot(
        String locationId,
        String timezone,
        Instant generatedAt,
        String source,
        List<Entry> items) {

    public record Entry(Instant time, WeatherMetrics metrics) {
    }
}
