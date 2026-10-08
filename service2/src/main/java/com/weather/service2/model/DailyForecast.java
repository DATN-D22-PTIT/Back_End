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
 * Dự báo theo ngày cho một vùng, collection daily_forecasts. forecastDate là chuỗi yyyy-MM-dd.
 */
@Document(collection = MongoCollections.DAILY_FORECASTS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DailyForecast {

    @Id
    private ObjectId id;

    private String regionCode;

    private String forecastDate;

    private Instant issuedAt;

    private DailyMetrics metrics;

    /** Phiên bản bộ chỉ số (constant/MetricsSchema); thiếu = phiên bản 1. */
    private Integer metricsVersion;

    private String sourceType;

    private String sourceCode;

    private String modelVersionId;

    private Instant createdAt;
}
