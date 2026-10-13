package com.weather.service1.dto.response;

import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.NotificationScope;
import com.weather.service1.model.NotificationType;

import java.util.Map;

/**
 * Cài đặt thông báo hiệu lực của người dùng (GET / PUT /api/v1/notifications/settings): bật / tắt tổng, từng loại (SEVERE_WEATHER,
 * TEMPERATURE_ALERT, RAIN_ALERT, DAILY_SUMMARY, SYSTEM), phạm vi, mức tối thiểu của cảnh báo, giờ yên lặng, vị trí mặc định đã chọn
 * (mã tỉnh, null khi chưa chọn).
 */
public record NotificationSettingsResponse(boolean enabled, Map<NotificationType, Boolean> types, NotificationScope scope,
                                           AdvisoryLevel minLevel, QuietHours quietHours, String defaultRegionCode) {

    /** Giờ yên lặng "HH:mm" (giờ Việt Nam). */
    public record QuietHours(boolean enabled, String start, String end) {
    }
}
