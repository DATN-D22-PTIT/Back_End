package com.weather.service2.dto.response;

import java.util.List;

/** Chi tiết một địa điểm (UC2.1 GET /locations/{id}). */
public record LocationDetailResponse(
        String locationId,
        String name,
        String fullName,
        String level,
        String unitType,
        String parentId,
        Double lat,
        Double lon,
        Double areaKm2,
        Long population,
        List<Double> bbox) {
}
