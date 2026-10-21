package com.weather.simulation.repository;

import java.util.List;
import java.util.Map;

public interface AdministrativeBoundaryRepositoryCustom {

    /**
     * Mã các đơn vị cấp {@code level} có ranh giới giao với hình GeoJSON {@code geometry} ($geoIntersects), sắp tăng theo mã.
     * Hình không hợp lệ với MongoDB -> {@link IllegalArgumentException}.
     */
    List<String> findIntersectingCodes(String level, Map<String, Object> geometry);
}
