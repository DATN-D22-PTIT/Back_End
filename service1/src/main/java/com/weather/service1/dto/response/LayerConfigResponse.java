package com.weather.service1.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.util.List;

/** Một lớp thời tiết: stops = [[giá trị, "#rrggbb"], ...]. */
public record LayerConfigResponse(String key, String label, String unit, String metricField, List<List<Object>> stops,
                                  List<Double> ticks, @JsonIgnore int sortOrder) {

    /** Bản sao với tên lớp khác (tên đã dịch theo ngôn ngữ của request). */
    public LayerConfigResponse withLabel(String newLabel) {
        return new LayerConfigResponse(key, newLabel, unit, metricField, stops, ticks, sortOrder);
    }
}
