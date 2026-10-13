package com.weather.authen.model;

/**
 * Cách đăng nhập / đăng ký, ghi trong chi tiết nhật ký (after.method).
 */
public enum LoginMethod {
    PASSWORD,
    OTP,
    GOOGLE,
    MICROSOFT;

    /** Cách đăng nhập tương ứng với nhà cung cấp SSO. */
    public static LoginMethod of(AuthProvider provider) {
        return switch (provider) {
            case GOOGLE -> GOOGLE;
            case MICROSOFT -> MICROSOFT;
        };
    }
}
