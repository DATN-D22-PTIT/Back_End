package com.weather.authen.dto.response;

import java.time.Instant;
import java.util.List;

/**
 * Người dùng trên trang quản trị. {@code providers}: nhà cung cấp SSO đã liên kết (GOOGLE, MICROSOFT);
 * {@code lockReason} / {@code lockedAt} chỉ có khi status = LOCKED.
 */
public record AdminUserResponse(
        String id,
        String fullName,
        String email,
        String phone,
        String organization,
        String avatarUrl,
        List<String> roles,
        String status,
        boolean emailVerified,
        boolean phoneVerified,
        List<String> providers,
        Instant lastLoginAt,
        Instant createdAt,
        String lockReason,
        Instant lockedAt
) {
}
