package com.weather.service1.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Giá trị của một lớp thời tiết tại các điểm lưới (GET /api/v1/map/weather/grid), dùng vẽ bản đồ nhiệt (UC1.5): giờ hiện tại
 * hoặc giờ dự báo {@code time} (ISO +07:00, giờ đang hiển thị). points gồm điểm đất liền và 2 điểm biển Hoàng Sa / Trường Sa;
 * điểm chưa có giá trị bị bỏ qua.
 */
public record GridValuesResponse(String layer, String unit, String metricField, String observedAt, String time, boolean stale,
                                 String source, List<GridValue> points) {

    /** Giá trị lớp tại một điểm lưới; windDirection chỉ có với lớp gió / gió giật. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GridValue(double lat, double lon, Double value, Double windDirection) {
    }
}
