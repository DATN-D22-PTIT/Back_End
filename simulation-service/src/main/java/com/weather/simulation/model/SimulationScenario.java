package com.weather.simulation.model;

import com.weather.simulation.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Kịch bản mô phỏng (collection simulation_scenarios, UC3.1 / UC3.6). Vùng áp dụng theo areaType: PROVINCE
 * (targetRegionCode), ZONE (targetZoneCode, các tỉnh của vùng khí hậu), CUSTOM (customAreas tự vẽ, affectedRegionCodes tính
 * bằng $geoIntersects). regionCodes = danh sách tỉnh đã phân giải mà kịch bản bao phủ. adjustedParams: khóa tham số
 * (temperature, humidity, ...) -> giá trị điều chỉnh (xem app.simulation.params).
 */
@Document(collection = MongoCollections.SIMULATION_SCENARIOS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SimulationScenario {

    /** ObjectId (chuỗi hex trong API). */
    @Id
    private String id;

    private String name;

    @Field(write = Field.Write.ALWAYS)
    private String description;

    /** userId (hex) người tạo, lấy từ subject của JWT. */
    private String createdBy;

    /** PROVINCE | ZONE | CUSTOM. */
    private String areaType;

    @Field(write = Field.Write.ALWAYS)
    private String targetRegionCode;

    @Field(write = Field.Write.ALWAYS)
    private String targetZoneCode;

    private List<CustomArea> customAreas;

    private List<String> regionCodes;

    private ScenarioPeriod period;

    private Map<String, Double> adjustedParams;

    /** SHOCK | SUSTAINED (SimulationStatuses.MODE_*); null ở kịch bản cũ = SHOCK. */
    private String mode;

    /** Đợt thời tiết có thật của kịch bản; null = kịch bản tự đặt thông số. */
    private EventForcing event;

    /** READY (DRAFT / ARCHIVED giữ chỗ theo validator). */
    private String status;

    private Instant createdAt;

    private Instant updatedAt;

    /** Vùng người dùng tự vẽ: polygon GeoJSON, các tỉnh giao với polygon, tham số riêng của vùng (ghi đè tham số chung). */
    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class CustomArea {
        private String name;
        private Map<String, Object> polygon;
        private List<String> affectedRegionCodes;
        private Map<String, Double> adjustedParams;
    }

    /** Khoảng mô phỏng [start, end), end = start + hours giờ; start làm tròn xuống đầu giờ. */
    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ScenarioPeriod {
        private Instant start;
        private Instant end;
        private Integer hours;
    }
}
