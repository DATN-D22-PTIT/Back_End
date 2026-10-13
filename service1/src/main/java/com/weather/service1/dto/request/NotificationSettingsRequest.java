package com.weather.service1.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.Map;

/**
 * Cài đặt thông báo (PUT /api/v1/notifications/settings, cùng dạng với GET). types: loại -> bật / tắt (SEVERE_WEATHER,
 * TEMPERATURE_ALERT, RAIN_ALERT, DAILY_SUMMARY, SYSTEM); loại không gửi giữ giá trị hiện tại, loại lạ hoặc giá trị null -> 400
 * notification.settings.type.invalid. Giờ yên lặng bật thì start phải khác end (start &gt; end là khung qua nửa đêm).
 * defaultRegionCode: vị trí mặc định (mã tỉnh / thành phố, null hoặc rỗng = bỏ chọn); mã không phải tỉnh -> 400
 * notification.settings.defaultRegion.invalid.
 */
public record NotificationSettingsRequest(
        @NotNull(message = "{notification.settings.enabled.required}")
        Boolean enabled,

        @NotNull(message = "{notification.settings.types.required}")
        Map<String, Boolean> types,

        @NotNull(message = "{notification.settings.scope.invalid}")
        @Pattern(regexp = "FAVORITES|DEFAULT", message = "{notification.settings.scope.invalid}")
        String scope,

        @NotNull(message = "{notification.settings.minLevel.invalid}")
        @Pattern(regexp = "INFO|WARNING|DANGER", message = "{notification.settings.minLevel.invalid}")
        String minLevel,

        @NotNull(message = "{notification.settings.quietHours.required}")
        @Valid
        QuietHours quietHours,

        String defaultRegionCode) {

    /** Giờ yên lặng "HH:mm" (giờ Việt Nam). */
    public record QuietHours(
            @NotNull(message = "{notification.settings.quietHours.required}")
            Boolean enabled,

            @NotNull(message = "{notification.settings.quietHours.time.invalid}")
            @Pattern(regexp = "([01][0-9]|2[0-3]):[0-5][0-9]", message = "{notification.settings.quietHours.time.invalid}")
            String start,

            @NotNull(message = "{notification.settings.quietHours.time.invalid}")
            @Pattern(regexp = "([01][0-9]|2[0-3]):[0-5][0-9]", message = "{notification.settings.quietHours.time.invalid}")
            String end) {
    }
}
