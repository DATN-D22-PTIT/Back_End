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
 * Nguồn dữ liệu thời tiết (collection weather_data_sources). service1 quản lý các bản ghi {@link #OPEN_METEO},
 * {@link #OPEN_METEO_MARINE}, {@link #OPEN_METEO_FLOOD}, {@link #GDACS}: tạo nếu chưa có và cập nhật status / lastSyncAt sau
 * mỗi lượt thu thập.
 */
@Document(collection = MongoCollections.WEATHER_DATA_SOURCES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeatherDataSource {

    public static final String OPEN_METEO = "OPEN_METEO";
    public static final String OPEN_METEO_MARINE = "OPEN_METEO_MARINE";
    public static final String OPEN_METEO_FLOOD = "OPEN_METEO_FLOOD";
    public static final String GDACS = "GDACS";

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
        return external(OPEN_METEO, "Open-Meteo Forecast API", endpointUrl, now);
    }

    /** Open-Meteo Marine Weather API (sóng, nhiệt độ nước, dòng chảy, mực nước); URL app.marine.url. */
    public static WeatherDataSource openMeteoMarine(String endpointUrl, Instant now) {
        return external(OPEN_METEO_MARINE, "Open-Meteo Marine Weather API", endpointUrl, now);
    }

    /** Open-Meteo Flood API (lưu lượng sông GloFAS); URL app.flood.url. */
    public static WeatherDataSource openMeteoFlood(String endpointUrl, Instant now) {
        return external(OPEN_METEO_FLOOD, "Open-Meteo Flood API (GloFAS)", endpointUrl, now);
    }

    /** GDACS (EC-JRC / Liên Hợp Quốc): danh sách và đường đi bão; URL app.storm.event-list-url. */
    public static WeatherDataSource gdacs(String endpointUrl, Instant now) {
        return external(GDACS, "GDACS Tropical Cyclones", endpointUrl, now);
    }

    private static WeatherDataSource external(String id, String name, String endpointUrl, Instant now) {
        return WeatherDataSource.builder()
                .id(id)
                .name(name)
                .type("EXTERNAL_API")
                .connectionMethod("REST")
                .endpointUrl(endpointUrl)
                .coverageArea("Toàn cầu")
                .createdAt(now)
                .build();
    }
}
