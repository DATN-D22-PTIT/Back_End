package com.weather.service2.model;

import com.weather.service2.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;
import java.util.Map;

/**
 * Nhật ký một lượt thu thập dữ liệu thời tiết (collection raw_weather_ingestions, cùng hình dạng với bản ghi của service1).
 * regionCode / dataPath / errorMessage luôn được ghi (kể cả null) theo hợp đồng chung.
 */
@Document(collection = MongoCollections.RAW_WEATHER_INGESTIONS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RawWeatherIngestion {

    /** ObjectId do driver sinh khi ghi. */
    @Id
    private String id;

    private String sourceCode;

    /** TABLE | TEXT | JSON | IMAGE | FILE. */
    private String dataType;

    private Instant collectedAt;

    @Field(write = Field.Write.ALWAYS)
    private String regionCode;

    /** PENDING | PROCESSING | PROCESSED | FAILED. */
    private String status;

    /** Mô tả ngắn dữ liệu đã ghi (collection, độ chi tiết, phạm vi). */
    @Field(write = Field.Write.ALWAYS)
    private String dataPath;

    @Field(write = Field.Write.ALWAYS)
    private String errorMessage;

    private Instant processedAt;

    private Instant createdAt;

    private Content content;

    /** Nội dung riêng của service: job, thời gian chạy và số liệu tóm tắt. */
    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Content {

        private String job;

        private String service;

        private long durationMs;

        private Map<String, Object> summary;
    }
}
