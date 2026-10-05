package com.weather.service1.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * Khung giờ đi làm / tan làm của người dùng (thay toàn bộ). Giờ "HH:mm"; số khung (1 tới app.advisory.commute.max-windows)
 * và start < end được kiểm tra ở service -> 400 advisory.commute.invalid.
 */
public record CommuteWindowsRequest(
        @NotNull(message = "{advisory.commute.windows.required}")
        List<@NotNull(message = "{advisory.commute.windows.required}") @Valid Window> windows) {

    /** Một khung giờ, start < end trong cùng ngày. */
    public record Window(
            @NotNull(message = "{advisory.commute.time.invalid}")
            @Pattern(regexp = "([01][0-9]|2[0-3]):[0-5][0-9]", message = "{advisory.commute.time.invalid}")
            String start,

            @NotNull(message = "{advisory.commute.time.invalid}")
            @Pattern(regexp = "([01][0-9]|2[0-3]):[0-5][0-9]", message = "{advisory.commute.time.invalid}")
            String end) {
    }
}
