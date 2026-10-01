package com.weather.service1.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/** Giá trị một lớp thời tiết cho bản đồ (GET /api/v1/map/weather). */
public record LayerValuesResponse(String layer, String unit, String metricField, String observedAt, boolean stale,
                                  String source, List<LayerValue> values) {

    /** Giá trị lớp tại một tỉnh / xã; windDirection, u, v chỉ có với lớp gió, probability chỉ có với lớp mưa. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LayerValue(String code, Double value, Double windDirection, Double u, Double v, Double probability,
                             double lat, double lon) {
    }
}
