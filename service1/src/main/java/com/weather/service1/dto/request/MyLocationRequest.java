package com.weather.service1.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * Vị trí hiện tại của người dùng (GPS trình duyệt hoặc chọn tay trên bản đồ).
 */
public record MyLocationRequest(
        @NotNull(message = "{geo.lat.required}")
        @DecimalMin(value = "-90", message = "{geo.lat.range}")
        @DecimalMax(value = "90", message = "{geo.lat.range}")
        Double lat,

        @NotNull(message = "{geo.lon.required}")
        @DecimalMin(value = "-180", message = "{geo.lon.range}")
        @DecimalMax(value = "180", message = "{geo.lon.range}")
        Double lon,

        @PositiveOrZero(message = "{geo.accuracy.negative}")
        Double accuracy,

        @Pattern(regexp = "GPS|MANUAL|IP", message = "{geo.location.source.invalid}")
        String source) {
}
