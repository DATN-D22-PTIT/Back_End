package com.weather.simulation.model;

import com.weather.simulation.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

/**
 * Đơn vị hành chính (collection administrative_boundaries, chỉ đọc; service1 / script seed ghi). Chỉ đọc các trường cần cho
 * mô phỏng; geometry chỉ dùng trong truy vấn không gian ($geoIntersects), không đọc vào Java.
 */
@Document(collection = MongoCollections.ADMINISTRATIVE_BOUNDARIES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AdministrativeBoundary {

    /** Mã chính thức: tỉnh 2 chữ số, xã 5 chữ số. */
    @MongoId(FieldType.STRING)
    private String id;

    private String name;

    /** PROVINCE | COMMUNE. */
    private String level;

    /** Mã tỉnh của xã; tỉnh: null. */
    private String parentCode;

    private GeoJsonPoint centroid;

    /** Diện tích (km²); gửi sang ai-engine để tính bán kính vùng điều chỉnh của tỉnh. */
    private Double areaKm2;
}
