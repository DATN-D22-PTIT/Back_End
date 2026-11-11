package com.weather.service1.service;

import com.weather.service1.dto.request.DeviceRequest;
import com.weather.service1.dto.response.DeviceResponse;

/**
 * Thiết bị nhận thông báo đẩy của người dùng đăng nhập (userId từ access token; thiếu -> 401 error.unauthorized). App gọi
 * {@link #register} sau khi đăng nhập và mỗi lần mở (token FCM có thể đổi), {@link #unregister} trước khi đăng xuất.
 */
public interface DeviceService {

    /**
     * Lưu / làm mới thiết bị theo token (token đang thuộc người khác thì chuyển sang người này); giữ tối đa
     * app.notification.push.max-devices-per-user thiết bị dùng gần nhất của người dùng.
     */
    DeviceResponse register(String userId, DeviceRequest request);

    /** Bỏ thiết bị {@code token} của người dùng; không có (đã bỏ / của người khác) vẫn coi là thành công. */
    void unregister(String userId, String token);
}
