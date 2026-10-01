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
import java.util.Map;

/**
 * Nguồn dữ liệu thời tiết (collection weather_data_sources). service1 chỉ quản lý bản ghi {@link #OPEN_METEO}:
 * tạo nếu chưa có và cập nhật status / lastSyncAt sau mỗi lượt thu thập.
 */
@Document(collection = MongoCollections.WEATHER_DATA_SOURCES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeatherDataSource {

    public static final String OPEN_METEO = "OPEN_METEO";

    @MongoId(FieldType.STRING)
    private String id;

    private String name;

    /** EXTERNAL_API | SENSOR | SATELLITE | RADAR | MANUAL. */
    private String type;

    /** REST | FTP | FILE_UPLOAD | STREAM | MANUAL. */
    private String connectionMethod;

    private String endpointUrl;

    private String coverageArea;

    /** Cấu hình riêng của nguồn (do script seed ghi, service1 không đọc / ghi). */
    private Map<String, Object> config;

    /** ACTIVE | INACTIVE | ERROR. */
    private String status;

    private Instant lastSyncAt;

    private Instant createdAt;

    private Instant updatedAt;

    /**
     * Thông tin cố định của nguồn Open-Meteo (dùng khi tạo mới bản ghi) – một chỗ duy nhất cho seeder và job thu thập.
     * URL lấy từ cấu hình app.weather.open-meteo-url.
     */
    public static WeatherDataSource openMeteo(String endpointUrl, Instant now) {
        return WeatherDataSource.builder()
                .id(OPEN_METEO)
                .name("Open-Meteo Forecast API")
                .type("EXTERNAL_API")
                .connectionMethod("REST")
                .endpointUrl(endpointUrl)
                .coverageArea("Toàn cầu")
                .createdAt(now)
                .build();
    }
}
