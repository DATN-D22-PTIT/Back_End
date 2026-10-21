package com.weather.service2.model;

import com.weather.service2.constant.ForecastSources;
import com.weather.service2.constant.MongoCollections;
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
 * Nguồn dữ liệu thời tiết (collection weather_data_sources, _id = mã nguồn). service2 chỉ quản lý bản ghi
 * {@link ForecastSources#OPEN_METEO_ARCHIVE}: tạo nếu chưa có, cập nhật status / lastSyncAt sau mỗi lượt job quan trắc
 * (không bao giờ ghi đè trạng thái INACTIVE do quản trị viên đặt).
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

    private String endpointUrl;

    private String coverageArea;

    /** Cấu hình riêng của nguồn (do script seed / trang quản trị ghi, service2 không đọc / ghi). */
    private Map<String, Object> config;

    /** ACTIVE | INACTIVE | ERROR. */
    private String status;

    private Instant lastSyncAt;

    private Instant createdAt;

    private Instant updatedAt;

    /** Thông tin cố định của nguồn Open-Meteo Historical (dùng khi bản ghi chưa có); URL = app.forecast.archive-url. */
    public static WeatherDataSource openMeteoArchive(String endpointUrl, Instant now) {
        return WeatherDataSource.builder()
                .id(ForecastSources.OPEN_METEO_ARCHIVE)
                .name("Open-Meteo Historical (ERA5)")
                .type("EXTERNAL_API")
                .connectionMethod("REST")
                .endpointUrl(endpointUrl)
                .coverageArea("Toàn cầu")
                .createdAt(now)
                .build();
    }
}
