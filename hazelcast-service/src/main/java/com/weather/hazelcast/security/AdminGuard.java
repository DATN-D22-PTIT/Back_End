package com.weather.hazelcast.security;

import com.weather.commons.exception.AppException;

import java.util.Arrays;

/**
 * Kiểm tra quyền ADMIN dựa trên header X-User-Roles do api-gateway gắn sau khi xác thực JWT.
 * Gateway xóa header này từ client nên chỉ tin được khi request đi qua gateway.
 */
public final class AdminGuard {

    public static final String HEADER_USER_ROLES = "X-User-Roles";

    private AdminGuard() {
    }

    public static void requireAdmin(String rolesHeader) {
        if (!hasAdmin(rolesHeader)) {
            throw AppException.forbidden("Bạn không có quyền quản trị cache");
        }
    }

    static boolean hasAdmin(String rolesHeader) {
        if (rolesHeader == null || rolesHeader.isBlank()) {
            return false;
        }
        return Arrays.stream(rolesHeader.split(","))
                .map(String::trim)
                .map(r -> r.startsWith("ROLE_") ? r.substring(5) : r)
                .anyMatch("ADMIN"::equalsIgnoreCase);
    }
}
