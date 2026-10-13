package com.weather.authen.model;

/**
 * Loại thao tác ghi vào nhật ký audit_logs (trường action). FE dịch nhãn theo mã.
 */
public enum AuditAction {
    /** Đăng nhập (mật khẩu, OTP, Google, Microsoft), cả thành công lẫn thất bại. */
    LOGIN,
    /** Đăng xuất một phiên hoặc mọi thiết bị. */
    LOGOUT,
    /** Tạo tài khoản mới khi tự đăng ký (mật khẩu, lần đầu đăng nhập OTP / SSO). */
    REGISTER,
    /** Đổi mật khẩu hoặc đặt mật khẩu lần đầu. */
    PASSWORD_CHANGE,
    /** Quản trị viên đổi vai trò của người dùng. */
    ROLE_CHANGE,
    /** Quản trị viên khóa tài khoản. */
    USER_LOCK,
    /** Quản trị viên mở khóa tài khoản. */
    USER_UNLOCK,
    /** Quản trị viên tạo tài khoản. */
    USER_CREATE,
    /** Người dùng cập nhật hồ sơ cá nhân. */
    PROFILE_UPDATE
}
