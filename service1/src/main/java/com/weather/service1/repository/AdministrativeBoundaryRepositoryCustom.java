package com.weather.service1.repository;

import com.weather.service1.model.AdministrativeBoundary;
import com.weather.service1.repository.support.BulkResult;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;

import java.util.List;
import java.util.Optional;

/** Ghi hàng loạt và truy vấn không gian trên administrative_boundaries (kết quả truy vấn chỉ có _id, parentCode). */
public interface AdministrativeBoundaryRepositoryCustom {

    /**
     * Upsert ranh giới tỉnh, bulk không thứ tự (bản ghi lỗi chỉ được ghi nhận). $set: hình học, bbox, tâm, cấp, loại,
     * parentCode (null), tên đầy đủ, vùng, ngày hiệu lực, nguồn, phiên bản; $setOnInsert: tên, searchName, diện tích,
     * dân số, trụ sở, mergedFrom (không ghi đè dữ liệu đã chỉnh sửa).
     */
    BulkResult upsertProvinces(List<AdministrativeBoundary> provinces);

    /** Upsert ranh giới xã ($set toàn bộ thuộc tính; bbox chỉ ghi khi có), bulk không thứ tự (bản ghi lỗi chỉ được ghi nhận). */
    BulkResult upsertCommunes(List<AdministrativeBoundary> communes);

    /**
     * Đơn vị đầu tiên theo cấp có ranh giới chứa điểm ($geoIntersects). Ranh giới đơn giản hóa có thể chồng lấn nhẹ
     * nên chỉ lấy kết quả đầu tiên.
     */
    Optional<AdministrativeBoundary> findFirstIntersecting(String level, GeoJsonPoint point);

    /**
     * Đơn vị theo cấp có ranh giới gần điểm nhất trong bán kính maxMeters, kèm khoảng cách ($geoNear trên index 2dsphere:
     * khoảng cách cầu, mét, tới ranh giới chứ không phải tới tâm; 0 nếu điểm nằm trong ranh giới).
     */
    Optional<NearestUnit> findNearest(String level, GeoJsonPoint point, double maxMeters);

    /** Kết quả {@link #findNearest}: mã đơn vị, mã đơn vị cha, khoảng cách (m) từ điểm tới ranh giới. */
    record NearestUnit(String code, String parentCode, double distanceMeters) {
    }
}
