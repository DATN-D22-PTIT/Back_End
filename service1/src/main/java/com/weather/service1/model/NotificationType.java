package com.weather.service1.model;

import java.util.List;
import java.util.Optional;

/**
 * Loại thông báo (trường type của notification_events / user_notifications, notificationType của notification_settings; khớp
 * NOTIFY_TYPES của database/mongodb/02_init_weather_db.js).
 */
public enum NotificationType {
    /** Thời tiết nguy hiểm: dông, mưa lớn, gió mạnh, bão, lũ, biển động, băng giá, sương mù (INFO, chỉ khi minLevel = INFO). */
    SEVERE_WEATHER,
    /** Nắng nóng, rét đậm / rét hại. */
    TEMPERATURE_ALERT,
    /** Mưa trong khung giờ đi làm sắp tới. */
    RAIN_ALERT,
    /** Bản tin sáng của vị trí mặc định. */
    DAILY_SUMMARY,
    /** Giữ chỗ cho mô phỏng (chưa phát sinh). */
    SIMULATION,
    /** Thông báo hệ thống do quản trị viên gửi. */
    SYSTEM;

    /** Các loại người dùng bật / tắt được (cài đặt, bộ lọc type của danh sách), theo thứ tự hiển thị. */
    public static final List<NotificationType> USER_TYPES =
            List.of(SEVERE_WEATHER, TEMPERATURE_ALERT, RAIN_ALERT, DAILY_SUMMARY, SYSTEM);

    /** Loại thông báo của một loại cảnh báo; nồm ẩm (HUMID) không phát thông báo. */
    public static Optional<NotificationType> forAdvisory(AdvisoryType type) {
        return switch (type) {
            case HEAT, HEAT_SEVERE, HEAT_EXTREME, COLD, COLD_SEVERE -> Optional.of(TEMPERATURE_ALERT);
            case HEAVY_RAIN, STRONG_WIND, FOG, THUNDERSTORM, FROST, ROUGH_SEA, STORM, FLOOD -> Optional.of(SEVERE_WEATHER);
            case HUMID -> Optional.empty();
        };
    }
}
