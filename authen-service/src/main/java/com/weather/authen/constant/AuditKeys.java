package com.weather.authen.constant;

/**
 * Tên dùng chung của nhật ký audit_logs: loại đối tượng (targetEntity) và khóa trong chi tiết before / after.
 */
public final class AuditKeys {

    /** targetEntity khi đối tượng là một tài khoản (targetId = users._id). */
    public static final String TARGET_USER = "USER";

    /** Cách đăng nhập / đăng ký (giá trị của LoginMethod). */
    public static final String METHOD = "method";
    /** Email / SĐT người dùng nhập khi đăng nhập thất bại mà không xác định được tài khoản. */
    public static final String IDENTIFIER = "identifier";
    /** true khi đăng xuất khỏi mọi thiết bị. */
    public static final String ALL_DEVICES = "allDevices";
    /** true khi đặt mật khẩu lần đầu (tài khoản SSO / OTP chưa có mật khẩu). */
    public static final String FIRST_PASSWORD = "firstPassword";
    public static final String ROLES = "roles";
    public static final String STATUS = "status";
    public static final String REASON = "reason";
    public static final String FULL_NAME = "fullName";
    public static final String EMAIL = "email";
    public static final String PHONE = "phone";
    public static final String ORGANIZATION = "organization";

    private AuditKeys() {
    }
}
