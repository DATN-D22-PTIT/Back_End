package com.weather.simulation.model;

import com.weather.simulation.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Nhật ký một lượt thu thập dữ liệu (collection raw_weather_ingestions, service1 / service2 ghi, chỉ đọc ở đây - UC5.1).
 * Trường content (riêng từng service) không đọc.
 */
@Document(collection = MongoCollections.RAW_WEATHER_INGESTIONS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RawWeatherIngestion {

    @Id
    private String id;

    private String sourceCode;

    /** TABLE | TEXT | JSON | IMAGE | FILE. */
    private String dataType;

    private Instant collectedAt;

    private String regionCode;

    /** PENDING | PROCESSING | PROCESSED | FAILED. */
    private String status;

    private String dataPath;

    private String errorMessage;

    private Instant processedAt;

    private Instant createdAt;
}
