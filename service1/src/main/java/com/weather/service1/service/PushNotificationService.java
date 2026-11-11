package com.weather.service1.service;

import com.weather.service1.model.NotificationEvent;
import com.weather.service1.model.UserNotification;

import java.util.Collection;
import java.util.Map;

/**
 * Thông báo đẩy tới điện thoại (FCM) cho thông báo mới tạo. Chạy ở nền (executor pushTaskExecutor), không ném lỗi, không làm
 * gì khi chưa cấu hình Firebase (app.notification.push.*). Nội dung dịch theo ngôn ngữ của từng thiết bị; token FCM báo không
 * hợp lệ thì xóa thiết bị.
 */
public interface PushNotificationService {

    /**
     * Đẩy các thông báo vừa tạo (user_notifications mới ghi, đã qua cài đặt / giờ yên lặng của người nhận) tới mọi thiết bị của
     * người nhận. {@code events}: _id sự kiện -> sự kiện.
     */
    void pushCreated(Collection<UserNotification> created, Map<String, NotificationEvent> events);

    /**
     * Đẩy thông báo hệ thống vừa gửi tới thiết bị của người dùng được nhận: bật tổng + loại SYSTEM, ngoài giờ yên lặng (DANGER
     * luôn đẩy) - cùng điều kiện với danh sách thông báo trong app.
     */
    void pushBroadcast(NotificationEvent event);
}
