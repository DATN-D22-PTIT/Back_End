package com.weather.service1.constant;

/**
 * Header định danh do api-gateway gắn sau khi kiểm tra access token (JwtAuthGlobalFilter; header cùng tên client tự gửi luôn bị
 * gateway xóa) và giá trị vai trò dùng để phân quyền.
 */
public final class UserHeaders {

    /** userId (subject của access token). */
    public static final String USER_ID = "X-User-Id";
    /** Vai trò của người dùng, nối bằng dấu phẩy (vd. "USER,ADMIN"). */
    public static final String USER_ROLES = "X-User-Roles";
    /** Mã phiên của khách (lưu vị trí khi chưa đăng nhập). */
    public static final String SESSION_ID = "X-Session-Id";
    /** Vai trò quản trị viên trong X-User-Roles (chấp nhận cả dạng "ROLE_ADMIN"). */
    public static final String ROLE_ADMIN = "ADMIN";

    private UserHeaders() {
    }
}
