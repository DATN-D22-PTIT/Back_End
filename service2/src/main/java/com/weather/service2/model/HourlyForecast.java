package com.weather.service2.model;

import com.weather.service2.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Dự báo theo giờ cho một vùng (regionCode), collection hourly_forecasts.
 * sourceType = EXTERNAL_API phải có sourceCode; AI_MODEL phải có modelVersionId (validator).
 */
@Document(collection = MongoCollections.HOURLY_FORECASTS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HourlyForecast {

    @Id
    private ObjectId id;

    /** Mã vùng nhận dự báo (= locationId của API). */
    private String regionCode;

    private Instant forecastTime;

    private Instant issuedAt;

    private WeatherMetrics metrics;

    /** Phiên bản bộ chỉ số (constant/MetricsSchema); thiếu = phiên bản 1 (pressure là áp suất mặt đất). */
    private Integer metricsVersion;

    private String sourceType;

    private String sourceCode;

    /** Chỉ có khi sourceType = AI_MODEL. */
    private String modelVersionId;

    private Instant createdAt;
}
