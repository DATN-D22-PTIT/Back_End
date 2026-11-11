package com.weather.service1.dto.response;

/**
 * Thiết bị vừa đăng ký: platform, locale, appVersion, registeredAt (lần đầu), lastSeenAt (ISO-8601 UTC), pushAvailable = máy chủ
 * đã cấu hình Firebase (false: vẫn lưu thiết bị nhưng chưa gửi được thông báo đẩy).
 */
public record DeviceResponse(String platform, String locale, String appVersion, String registeredAt, String lastSeenAt,
                             boolean pushAvailable) {
}
