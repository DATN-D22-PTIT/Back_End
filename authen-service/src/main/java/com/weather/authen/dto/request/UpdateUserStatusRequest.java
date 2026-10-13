package com.weather.authen.dto.request;

import com.weather.authen.model.UserStatus;
import jakarta.validation.constraints.NotNull;

/**
 * Khóa (LOCKED) / mở khóa (ACTIVE) tài khoản. {@code reason} tùy chọn, ghi vào tài khoản và nhật ký
 * (độ dài tối đa app.admin.max-lock-reason-length, service kiểm tra).
 */
public record UpdateUserStatusRequest(
        @NotNull(message = "{admin.status.required}")
        UserStatus status,

        String reason
) {
}
