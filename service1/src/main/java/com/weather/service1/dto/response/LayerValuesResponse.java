package com.weather.service1.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/**
 * Giá trị một lớp thời tiết cho bản đồ (GET /api/v1/map/weather). time = giờ đang hiển thị (ISO +07:00: tham số time, hoặc giờ
 * hiện tại khi không truyền); observedAt = thời điểm của số liệu (quan trắc 15 phút / giờ dự báo).
 */
public record LayerValuesResponse(String layer, String unit, String metricField, String observedAt, String time, boolean stale,
                                  String source, List<LayerValue> values) {

    /**
     * Giá trị lớp tại một tỉnh / xã; windDirection chỉ có với lớp gió / gió giật, u, v chỉ có với lớp gió, probability chỉ có
     * với lớp mưa; extra: chỉ số đi kèm theo lớp (constant/WeatherLayers.EXTRAS, vd. lớp nhiệt độ kèm feelsLike, humidity;
     * lớp gió kèm windGusts), cùng đơn vị với GET /map/weather/all, bỏ chỉ số không có số liệu.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record LayerValue(String code, Double value, Double windDirection, Double u, Double v, Double probability,
                             double lat, double lon, @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String, Double> extra) {
    }
}
