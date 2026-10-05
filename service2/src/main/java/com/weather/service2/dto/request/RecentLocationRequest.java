package com.weather.service2.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/** Body ghi nhận một địa điểm xem gần đây (UC2.2 POST /locations/recent). */
public record RecentLocationRequest(
        @NotBlank(message = "{forecast.location.required}")
        @Pattern(regexp = "^[0-9]{2}([0-9]{3})?$", message = "{location.recent.invalid}")
        String locationId) {
}
