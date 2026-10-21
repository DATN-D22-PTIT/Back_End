package com.weather.service1.constant;

/**
 * Header định danh phía client. Định danh người dùng đăng nhập KHÔNG lấy từ header (X-User-Id / X-User-Roles bị bỏ qua) mà từ
 * access token (Authorization: Bearer, xem config/SecurityConfig).
 */
public final class UserHeaders {

    /** Mã phiên của khách (lưu vị trí khi chưa đăng nhập). */
    public static final String SESSION_ID = "X-Session-Id";

    private UserHeaders() {
    }
}
