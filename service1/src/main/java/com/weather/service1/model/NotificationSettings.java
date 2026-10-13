package com.weather.service1.model;

import java.time.Instant;
import java.time.LocalTime;
import java.util.Map;

/**
 * Cài đặt thông báo hiệu lực của một người dùng (không phải @Document): mặc định app.notification.defaults đã ghép phần chung
 * (user_preferences.notifications) và từng loại (notification_settings). since = lần đầu lưu cài đặt (null khi chưa lưu);
 * defaultRegionCode = vị trí mặc định người dùng chọn (user_preferences.defaultRegionCode, null khi chưa chọn).
 */
public record NotificationSettings(boolean enabled, Map<NotificationType, Boolean> types, NotificationScope scope,
                                   AdvisoryLevel minLevel, QuietHours quietHours, Instant since, String defaultRegionCode) {

    public NotificationSettings {
        types = Map.copyOf(types);
    }

    /** Đang bật tổng và bật loại {@code type}. */
    public boolean allows(NotificationType type) {
        return enabled && Boolean.TRUE.equals(types.get(type));
    }

    /** true nếu thông báo mức {@code severity} bị chặn vì giờ yên lặng tại giờ địa phương {@code time} (DANGER luôn được báo). */
    public boolean quietFor(AdvisoryLevel severity, LocalTime time) {
        return severity != AdvisoryLevel.DANGER && quietHours != null && quietHours.covers(time);
    }
}
