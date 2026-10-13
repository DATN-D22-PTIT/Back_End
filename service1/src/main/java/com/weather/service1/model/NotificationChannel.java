package com.weather.service1.model;

/**
 * Kênh nhận thông báo (notification_settings.channel, user_notifications.channel). Hiện chỉ có thông báo trong ứng dụng;
 * EMAIL / SMS / PUSH của validator là giữ chỗ.
 */
public enum NotificationChannel {
    IN_APP
}
