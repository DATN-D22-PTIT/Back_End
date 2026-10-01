package com.weather.service1.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** Danh sách gợi ý / kết quả tìm kiếm địa điểm. */
public record SearchResponse(List<Item> items) {

    /**
     * Một gợi ý / kết quả tìm kiếm.
     *
     * @param type   PROVINCE | COMMUNE | LANDMARK | POI | ADDRESS
     * @param bbox   [minLon, minLat, maxLon, maxLat] (nếu có)
     * @param source LOCAL | PHOTON | NOMINATIM
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(String id, String type, String name, String subtitle, double lat, double lon, List<Double> bbox,
                       String provinceCode, String communeCode, String source) {

        /** Bản sao với phụ đề khác (vd. nhóm địa danh đã dịch theo ngôn ngữ của request). */
        public Item withSubtitle(String newSubtitle) {
            return new Item(id, type, name, newSubtitle, lat, lon, bbox, provinceCode, communeCode, source);
        }
    }
}
