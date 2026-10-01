package com.weather.service1.dto.response;

import java.util.List;

/** Chi tiết đơn vị hành chính. bbox = [minLon, minLat, maxLon, maxLat], centroid = [lon, lat]. */
public record UnitDetailResponse(String code, String name, String fullName, String level, String unitType,
                                 String parentCode, String parentName, Double areaKm2, Long population,
                                 String headquarters, List<String> mergedFrom, String region,
                                 List<Double> bbox, List<Double> centroid) {
}
