package com.weather.service1.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Phần chung của cài đặt thông báo (sub-document user_preferences.notifications, không phải @Document): bật / tắt tổng, phạm vi
 * vùng quan tâm, mức tối thiểu của cảnh báo, giờ yên lặng. Bật / tắt từng loại nằm ở notification_settings
 * ({@link NotificationSetting}). createdAt = lần đầu lưu (mốc nhận thông báo hệ thống), không đổi khi lưu lại.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationPreference {

    private Boolean enabled;

    private NotificationScope scope;

    private AdvisoryLevel minLevel;

    private QuietHours quietHours;

    private Instant createdAt;

    private Instant updatedAt;
}
