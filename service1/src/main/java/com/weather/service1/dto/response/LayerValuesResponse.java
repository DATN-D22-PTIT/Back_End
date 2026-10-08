package com.weather.service1.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Giá trị một lớp thời tiết cho bản đồ (GET /api/v1/map/weather). time = giờ đang hiển thị (ISO +07:00: tham số time, hoặc giờ
 * hiện tại khi không truyền); observedAt = thời điểm của số liệu (quan trắc 15 phút / giờ dự báo).
 */
public record LayerValuesResponse(String layer, String unit, String metricField, String observedAt, String time, boolean stale,
                                  String source, List<LayerValue> values) {

    /**
     * Giá trị lớp tại một tỉnh / xã; windDirection chỉ có với lớp gió / gió giật, u, v chỉ có với lớp gió, probability chỉ có
     * với lớp mưa.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LayerValue(String code, Double value, Double windDirection, Double u, Double v, Double probability,
                             double lat, double lon) {
    }
}
