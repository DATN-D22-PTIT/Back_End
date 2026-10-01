package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;
import java.util.List;

/**
 * Cấu hình một lớp thời tiết trên bản đồ (collection weather_layer_configs). Seeder chỉ thêm lớp còn thiếu,
 * không ghi đè cấu hình quản trị viên đã sửa.
 */
@Document(collection = MongoCollections.WEATHER_LAYER_CONFIGS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeatherLayerConfig {

    /** Khóa lớp: temp | cloud | wind | rain... */
    @MongoId(FieldType.STRING)
    private String id;

    private String displayName;

    /** Trường trong METRICS (temp, cloudCover, windSpeed, precipitation...). */
    private String metricField;

    private String unit;

    /** [[giá trị, "#rrggbb"], ...]; giá trị có thể lưu dạng int (script seed) hoặc double. */
    private List<List<Object>> stops;

    private List<Double> ticks;

    private Integer sortOrder;

    private Boolean active;

    private Instant updatedAt;
}
