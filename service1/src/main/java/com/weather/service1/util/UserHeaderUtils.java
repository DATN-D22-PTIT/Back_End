package com.weather.service1.util;

import com.weather.commons.exception.AppException;

import java.util.Arrays;

/**
 * Đọc định danh do api-gateway gắn (X-User-Id, X-User-Roles; xem constant/UserHeaders): bắt buộc đăng nhập, kiểm tra vai trò.
 */
public final class UserHeaderUtils {

    private static final String ROLE_PREFIX = "ROLE_";

    private UserHeaderUtils() {
    }

    /** userId đã bỏ khoảng trắng; thiếu / rỗng -> 401 error.unauthorized. */
    public static String requireUser(String userId) {
        String uid = userId == null ? "" : userId.trim();
        if (uid.isEmpty()) {
            throw AppException.unauthorized("error.unauthorized");
        }
        return uid;
    }

    /** true nếu X-User-Roles ("USER,ADMIN"; chấp nhận cả "ROLE_ADMIN", không phân biệt hoa thường) có vai trò {@code role}. */
    public static boolean hasRole(String rolesHeader, String role) {
        if (rolesHeader == null || rolesHeader.isBlank()) {
            return false;
        }
        return Arrays.stream(rolesHeader.split(","))
                .map(String::trim)
                .map(r -> r.regionMatches(true, 0, ROLE_PREFIX, 0, ROLE_PREFIX.length()) ? r.substring(ROLE_PREFIX.length()) : r)
                .anyMatch(role::equalsIgnoreCase);
    }

    /** Thiếu userId -> 401 error.unauthorized; không có vai trò {@code role} -> 403 error.forbidden. Trả userId. */
    public static String requireRole(String userId, String rolesHeader, String role) {
        String uid = requireUser(userId);
        if (!hasRole(rolesHeader, role)) {
            throw AppException.forbidden("error.forbidden");
        }
        return uid;
    }
}
