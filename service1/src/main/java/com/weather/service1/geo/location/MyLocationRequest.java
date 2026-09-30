package com.weather.service1.geo.location;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * Vị trí hiện tại của người dùng (GPS trình duyệt hoặc chọn tay trên bản đồ).
 */
public record MyLocationRequest(
        @NotNull(message = "Thiếu vĩ độ (lat)")
        @DecimalMin(value = "-90", message = "Vĩ độ phải trong khoảng -90 đến 90")
        @DecimalMax(value = "90", message = "Vĩ độ phải trong khoảng -90 đến 90")
        Double lat,

        @NotNull(message = "Thiếu kinh độ (lon)")
        @DecimalMin(value = "-180", message = "Kinh độ phải trong khoảng -180 đến 180")
        @DecimalMax(value = "180", message = "Kinh độ phải trong khoảng -180 đến 180")
        Double lon,

        @PositiveOrZero(message = "Độ chính xác (mét) không được âm")
        Double accuracy,

        @Pattern(regexp = "GPS|MANUAL|IP", message = "source chỉ nhận GPS, MANUAL hoặc IP")
        String source) {
}
