package com.weather.security.jwt;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Quy ước lỗi xác thực dùng chung: token HẾT HẠN -> 403 {@link #TOKEN_EXPIRED_CODE} (client làm mới token rồi gọi lại);
 * thiếu token / token sai -> 401. {@link JwtAuthenticationFilter} đánh dấu request có token hết hạn bằng thuộc tính
 * {@link #TOKEN_EXPIRED_ATTRIBUTE} để AuthenticationEntryPoint của từng service chọn mã trả về.
 */
public final class JwtAuthErrors {

    /** Thuộc tính request (Boolean.TRUE) khi access token đúng chữ ký nhưng đã hết hạn. */
    public static final String TOKEN_EXPIRED_ATTRIBUTE = "com.weather.security.jwt.TOKEN_EXPIRED";

    /** Mã lỗi (khóa i18n) khi access token hết hạn. */
    public static final String TOKEN_EXPIRED_CODE = "auth.token.expired";

    private JwtAuthErrors() {
    }

    /** true nếu {@link JwtAuthenticationFilter} đã đánh dấu request có access token hết hạn. */
    public static boolean isTokenExpired(HttpServletRequest request) {
        return Boolean.TRUE.equals(request.getAttribute(TOKEN_EXPIRED_ATTRIBUTE));
    }
}
