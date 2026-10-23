package com.weather.commons.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Exception nghiệp vụ, mang theo HTTP status và khóa message (i18n) để GlobalExceptionHandler dịch theo
 * ngôn ngữ của request. Ví dụ: {@code AppException.conflict("auth.email.exists")},
 * {@code AppException.badRequest("geo.radius.tooLarge", 50)}.
 */
@Getter
public class AppException extends RuntimeException {

    private final HttpStatus status;
    /** Khóa message trong file i18n, đồng thời là mã lỗi trả cho client (trường {@code code}). */
    private final String messageKey;
    private final transient Object[] args;

    public AppException(HttpStatus status, String messageKey, Object... args) {
        super(messageKey);
        this.status = status;
        this.messageKey = messageKey;
        this.args = args;
    }

    public static AppException badRequest(String messageKey, Object... args) {
        return new AppException(HttpStatus.BAD_REQUEST, messageKey, args);
    }

    /**
     * 401: mọi lỗi xác thực / phân quyền KHÔNG phải token hết hạn (thiếu / sai token, không đủ quyền {@code error.forbidden},
     * tài khoản bị khóa...), phân biệt bằng {@code code}.
     */
    public static AppException unauthorized(String messageKey, Object... args) {
        return new AppException(HttpStatus.UNAUTHORIZED, messageKey, args);
    }

    /**
     * 403: CHỈ dùng khi token hết hạn (quy ước của nhóm: client bắt 403 = hết hạn -> làm mới / lấy token mới). Lỗi khác dùng
     * {@link #unauthorized}.
     */
    public static AppException tokenExpired(String messageKey, Object... args) {
        return new AppException(HttpStatus.FORBIDDEN, messageKey, args);
    }

    public static AppException notFound(String messageKey, Object... args) {
        return new AppException(HttpStatus.NOT_FOUND, messageKey, args);
    }

    public static AppException conflict(String messageKey, Object... args) {
        return new AppException(HttpStatus.CONFLICT, messageKey, args);
    }

    public static AppException tooManyRequests(String messageKey, Object... args) {
        return new AppException(HttpStatus.TOO_MANY_REQUESTS, messageKey, args);
    }

    public static AppException serviceUnavailable(String messageKey, Object... args) {
        return new AppException(HttpStatus.SERVICE_UNAVAILABLE, messageKey, args);
    }
}
