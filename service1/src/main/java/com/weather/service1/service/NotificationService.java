package com.weather.service1.service;

import com.weather.service1.dto.response.NotificationItemResponse;
import com.weather.service1.dto.response.NotificationListResponse;
import com.weather.service1.dto.response.ReadAllResponse;
import com.weather.service1.dto.response.UnreadCountResponse;

/**
 * Thông báo của người dùng đăng nhập (user_notifications + notification_events; userId lấy từ access token, thiếu -> 401
 * error.unauthorized). Trước khi lấy danh sách / đếm, thông báo hệ thống (audience ALL) còn hạn được tạo lười cho người dùng nếu
 * người dùng bật tổng + SYSTEM, sự kiện tạo sau lần đầu lưu cài đặt hoặc trong app.notification.system-lookback, và không rơi vào
 * giờ yên lặng (trừ DANGER). Tiêu đề / nội dung dịch theo Accept-Language.
 */
public interface NotificationService {

    /**
     * Trang thông báo (chưa xóa), mới nhất trước. {@code status}: all (mặc định) | unread, khác -> 400 notification.status.invalid;
     * {@code type}: một loại của cài đặt (SEVERE_WEATHER, TEMPERATURE_ALERT, RAIN_ALERT, DAILY_SUMMARY, SYSTEM), khác -> 400
     * notification.type.invalid; {@code page} từ 0 (âm -> 0), {@code size} mặc định app.notification.default-page-size, kẹp trong
     * [1, max-page-size].
     */
    NotificationListResponse list(String userId, String status, String type, Integer page, Integer size);

    /** Số thông báo chưa đọc (chưa xóa). */
    UnreadCountResponse unreadCount(String userId);

    /** Đánh dấu đã đọc thông báo có id sự kiện {@code id}; không có / đã xóa / của người khác -> 404 notification.notFound. */
    NotificationItemResponse markRead(String userId, String id);

    /** Đánh dấu mọi thông báo chưa đọc là đã đọc; trả số thông báo đổi. */
    ReadAllResponse markAllRead(String userId);

    /** Ẩn thông báo khỏi danh sách của người dùng; không có / đã xóa -> 404 notification.notFound. */
    void delete(String userId, String id);
}
