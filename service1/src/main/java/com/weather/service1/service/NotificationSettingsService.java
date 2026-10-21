package com.weather.service1.service;

import com.weather.service1.dto.request.NotificationSettingsRequest;
import com.weather.service1.dto.response.NotificationSettingsResponse;
import com.weather.service1.model.NotificationSettings;
import com.weather.service1.model.UserPreference;

import java.util.Map;

/**
 * Cài đặt thông báo của người dùng đăng nhập (userId lấy từ access token; thiếu -> 401 error.unauthorized). Phần chung (bật / tắt
 * tổng, phạm vi, mức tối thiểu, giờ yên lặng) lưu ở user_preferences.notifications, vị trí mặc định ở
 * user_preferences.defaultRegionCode, bật / tắt từng loại ở notification_settings (kênh IN_APP, regionCode null). Trường chưa lưu
 * dùng mặc định app.notification.defaults.
 */
public interface NotificationSettingsService {

    /** Cài đặt hiệu lực (chưa lưu -> mặc định); không ghi gì. */
    NotificationSettingsResponse get(String userId);

    /**
     * Lưu cài đặt (thay phần chung; loại có trong types được ghi, loại không gửi giữ giá trị hiện tại; ghi đủ mọi loại vào
     * notification_settings). Loại lạ / giá trị null -> 400 notification.settings.type.invalid; giờ yên lặng bật mà start = end
     * -> 400 notification.settings.quietHours.invalid; defaultRegionCode (null / rỗng = bỏ chọn) không phải mã tỉnh -> 400
     * notification.settings.defaultRegion.invalid. Trả cài đặt hiệu lực sau khi lưu.
     */
    NotificationSettingsResponse save(String userId, NotificationSettingsRequest request);

    /** Cài đặt hiệu lực (model) của một người dùng. */
    NotificationSettings effective(String userId);

    /**
     * Cài đặt hiệu lực của nhiều người dùng (job sinh thông báo): {@code preferences} = userId -> user_preferences đã nạp (cần
     * notifications, defaultRegionCode; null khi người dùng chưa có bản ghi); dòng từng loại nạp một lượt.
     */
    Map<String, NotificationSettings> effective(Map<String, UserPreference> preferences);
}
