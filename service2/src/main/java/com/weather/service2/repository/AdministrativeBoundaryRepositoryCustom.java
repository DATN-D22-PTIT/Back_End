package com.weather.service2.repository;

import com.weather.service2.model.AdministrativeBoundary;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;

import java.util.List;
import java.util.Optional;

public interface AdministrativeBoundaryRepositoryCustom {

    /** Đơn vị cấp level chứa điểm (2dsphere $geoIntersects). */
    Optional<AdministrativeBoundary> findFirstIntersecting(String level, GeoJsonPoint point);

    /** Đơn vị cấp level gần điểm nhất trong bán kính maxMeters ($near). */
    Optional<AdministrativeBoundary> findNearest(String level, GeoJsonPoint point, double maxMeters);

    /** Tìm theo searchName không dấu: ưu tiên khớp tiền tố, rồi khớp chứa; sắp theo cấp (tỉnh trước) rồi tên. */
    List<AdministrativeBoundary> search(String normalized, int limit);
}
