package com.weather.service1.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Một mốc giờ dự báo của một tỉnh dùng cho luật cảnh báo (không phải @Document: service1 không ghi hourly_forecasts, dữ liệu
 * lấy từ service2 GET /api/v1/forecast/hourly). issuedAt = generatedAt của service2. Cũng là phần tử JSON của
 * {@link ForecastSeries} trên Hazelcast advisories.
 */
@Getter
@Setter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class ForecastPoint {

    private String regionCode;

    /** Mốc giờ dự báo (UTC). */
    private Instant forecastTime;

    /** Lượt phát hành (generatedAt của service2). */
    private Instant issuedAt;

    private ForecastMetrics metrics;
}
