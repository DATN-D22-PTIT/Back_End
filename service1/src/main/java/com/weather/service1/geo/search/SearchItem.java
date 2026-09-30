package com.weather.service1.geo.search;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Một gợi ý / kết quả tìm kiếm.
 *
 * @param type   PROVINCE | COMMUNE | LANDMARK | POI | ADDRESS
 * @param bbox   [minLon, minLat, maxLon, maxLat] (nếu có)
 * @param source LOCAL | PHOTON | NOMINATIM
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SearchItem(String id, String type, String name, String subtitle, double lat, double lon, List<Double> bbox,
                         String provinceCode, String communeCode, String source) {
}
