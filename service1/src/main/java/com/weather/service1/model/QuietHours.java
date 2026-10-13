package com.weather.service1.model;

import com.weather.service1.util.CommuteWindowUtils;

import java.time.LocalTime;

/**
 * Giờ yên lặng của người dùng ("HH:mm", giờ địa phương app.weather.timezone): trong khung này không tạo thông báo mức thấp hơn
 * DANGER. start &gt; end là khung qua nửa đêm (vd. 22:00 - 06:00). Nhúng trong user_preferences.notifications.quietHours.
 */
public record QuietHours(Boolean enabled, String start, String end) {

    /** true nếu đang bật và {@code time} nằm trong [start, end) (qua nửa đêm khi start &gt; end); start = end hoặc giờ sai -> false. */
    public boolean covers(LocalTime time) {
        if (!Boolean.TRUE.equals(enabled)) {
            return false;
        }
        try {
            LocalTime s = CommuteWindowUtils.time(start);
            LocalTime e = CommuteWindowUtils.time(end);
            if (s.equals(e)) {
                return false;
            }
            return s.isBefore(e) ? !time.isBefore(s) && time.isBefore(e) : !time.isBefore(s) || time.isBefore(e);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
