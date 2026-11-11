package com.weather.service1.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Đăng ký thiết bị nhận thông báo đẩy (POST /api/v1/notifications/devices). token = FCM registration token của app
 * (FirebaseMessaging.getToken()); locale = ngôn ngữ nội dung đẩy (vi | en, trống = mặc định của hệ thống).
 */
public record DeviceRequest(
        @NotBlank(message = "{notification.device.token.required}")
        @Size(max = 4096, message = "{notification.device.token.required}")
        String token,

        @NotBlank(message = "{notification.device.platform.invalid}")
        @Pattern(regexp = "ANDROID|IOS|WEB", message = "{notification.device.platform.invalid}")
        String platform,

        @Pattern(regexp = "[a-z]{2}(-[A-Z]{2})?", message = "{notification.device.locale.invalid}")
        String locale,

        @Size(max = 50, message = "{notification.device.appVersion.invalid}")
        String appVersion) {
}
