package com.weather.service2.model;

import com.weather.service2.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.util.List;
import java.util.Map;

/**
 * Đơn vị hành chính hiện hành (tỉnh/xã), collection administrative_boundaries.
 * geometry chỉ dùng cho truy vấn không gian, không đọc vào Java (bỏ qua projection).
 */
@Document(collection = MongoCollections.ADMINISTRATIVE_BOUNDARIES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdministrativeBoundary {

    public static final String LEVEL_PROVINCE = "PROVINCE";
    public static final String LEVEL_COMMUNE = "COMMUNE";
    /** Độ dài mã tỉnh (2 chữ số); mã xã / phường 5 chữ số. */
    public static final int PROVINCE_CODE_LENGTH = 2;

    /** Mã chính thức: tỉnh 2 chữ số, xã 5 chữ số. */
    @MongoId(FieldType.STRING)
    private String id;

    private String name;

    /** Tên không dấu, chữ thường (tìm kiếm). */
    private String searchName;

    private String fullName;

    /** {@link #LEVEL_PROVINCE} | {@link #LEVEL_COMMUNE}. */
    private String level;

    private String unitType;

    /** Mã tỉnh của xã; tỉnh: null. */
    private String parentCode;

    private String region;

    /** GeoJSON Polygon / MultiPolygon (không đọc trong Java). */
    private Map<String, Object> geometry;

    private GeoJsonPoint centroid;

    /** [minLon, minLat, maxLon, maxLat]. */
    private List<Double> bbox;

    private Double areaKm2;

    private Long population;

    private String headquarters;

    private List<String> mergedFrom;
}
