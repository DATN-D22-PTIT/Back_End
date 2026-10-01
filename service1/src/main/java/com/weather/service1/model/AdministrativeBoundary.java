package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Đơn vị hành chính hiện hành (34 tỉnh + 3.321 xã, sau 01/07/2025), collection administrative_boundaries.
 * <p>geometry là GeoJSON Polygon / MultiPolygon giữ nguyên như nguồn PIP, không bao giờ đọc trong Java: mọi truy vấn đọc
 * đều bỏ geometry qua projection (bản ghi tới ~259 KB). Chỉ ghi bằng upsert từng trường ($set / $setOnInsert) ở GeoSeeder.
 * <p>Index (config/MongoIndexInitializer): geo_boundaries_geometry (2dsphere), ix_boundaries_parent, ix_boundaries_search,
 * ix_boundaries_level.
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

    /** GeoJSON Polygon / MultiPolygon (giữ nguyên, không đọc trong Java). */
    private Map<String, Object> geometry;

    /** Tâm hiển thị (điểm nằm trong đơn vị). */
    private GeoJsonPoint centroid;

    /** [minLon, minLat, maxLon, maxLat]. */
    private List<Double> bbox;

    private Double areaKm2;

    private Long population;

    private String headquarters;

    /** Mã các đơn vị cũ được sáp nhập vào. */
    private List<String> mergedFrom;

    private Instant effectiveFrom;

    private String source;

    /** Hash file PIP đã seed (bỏ qua seed lại khi trùng). */
    private String sourceVersion;
}
