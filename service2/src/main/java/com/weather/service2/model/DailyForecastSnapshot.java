package com.weather.service2.model;

import java.time.Instant;
import java.util.List;

/** Ảnh chụp dự báo ngày để cache Hazelcast (không chứa text đã dịch). */
public record DailyForecastSnapshot(
        String locationId,
        Instant generatedAt,
        String source,
        List<Entry> items) {

    public record Entry(String date, DailyMetrics metrics) {
    }
}
