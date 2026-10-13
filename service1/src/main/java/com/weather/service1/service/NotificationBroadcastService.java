package com.weather.service1.service;

import com.weather.service1.dto.request.BroadcastRequest;
import com.weather.service1.dto.response.BroadcastListResponse;
import com.weather.service1.dto.response.BroadcastResponse;

/**
 * Thông báo hệ thống của quản trị viên (notification_events type SYSTEM, audience ALL): chỉ ADMIN theo X-User-Roles do gateway
 * gắn (thiếu X-User-Id -> 401 error.unauthorized, không phải ADMIN -> 403 error.forbidden). Người dùng nhận lười khi lấy danh
 * sách / đếm ({@link NotificationService}).
 */
public interface NotificationBroadcastService {

    /**
     * Gửi thông báo hệ thống: tiêu đề / nội dung bỏ khoảng trắng hai đầu, dài quá app.notification.broadcast.title-max-length /
     * content-max-length -> 400 notification.broadcast.title.tooLong / content.tooLong; link (tùy chọn) phải là đường dẫn trong
     * FE bắt đầu bằng "/", không khoảng trắng, tối đa link-max-length -> 400 notification.broadcast.link.invalid; expiresInHours
     * (mặc định default-expires-in-hours) trong [1, max-expires-in-hours] -> 400 notification.broadcast.expiresInHours.invalid.
     */
    BroadcastResponse send(String userId, String roles, BroadcastRequest request);

    /** Thông báo hệ thống đã gửi (cả đã hết hạn nhưng chưa bị TTL xóa), mới nhất trước; page / size như danh sách thông báo. */
    BroadcastListResponse list(String userId, String roles, Integer page, Integer size);
}
