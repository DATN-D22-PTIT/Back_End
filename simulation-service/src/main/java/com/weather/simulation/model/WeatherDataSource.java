package com.weather.simulation.model;

import com.weather.simulation.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;
import java.util.Map;

/**
 * Nguồn dữ liệu thời tiết (collection weather_data_sources, UC5.5): _id = mã nguồn. service1 / service2 cập nhật status /
 * lastSyncAt sau mỗi lượt job, nên mọi cập nhật ở đây chỉ $set đúng các trường quản trị (không ghi đè cả document).
 */
@Document(collection = MongoCollections.WEATHER_DATA_SOURCES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeatherDataSource {

    @MongoId(FieldType.STRING)
    private String id;

    private String name;

    /** EXTERNAL_API | SENSOR | SATELLITE | RADAR | MANUAL. */
    private String type;

    /** REST | FTP | FILE_UPLOAD | STREAM | MANUAL. */
    private String connectionMethod;

    @Field(write = Field.Write.ALWAYS)
    private String endpointUrl;

    @Field(write = Field.Write.ALWAYS)
    private String coverageArea;

    @Field(write = Field.Write.ALWAYS)
    private Map<String, Object> config;

    /** ACTIVE | INACTIVE | ERROR. */
    private String status;

    @Field(write = Field.Write.ALWAYS)
    private Instant lastSyncAt;

    private Instant createdAt;

    private Instant updatedAt;
}
