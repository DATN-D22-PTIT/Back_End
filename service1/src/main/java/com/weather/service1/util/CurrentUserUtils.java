package com.weather.service1.util;

import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtUserPrincipal;

import java.util.Collection;
import java.util.List;

/**
 * Định danh người dùng đăng nhập lấy từ access token (principal do JwtAuthenticationFilter của security-common đặt vào
 * SecurityContext): bắt buộc đăng nhập, kiểm tra vai trò. Không đọc header X-User-* của client.
 */
public final class CurrentUserUtils {

    private static final String ROLE_PREFIX = "ROLE_";

    private CurrentUserUtils() {
    }

    /** userId (subject của token) hoặc null khi là khách (không có / token sai). */
    public static String userId(JwtUserPrincipal principal) {
        return principal == null ? null : principal.userId();
    }

    /** Vai trò trong token (rỗng khi là khách). */
    public static List<String> roles(JwtUserPrincipal principal) {
        return principal == null || principal.roles() == null ? List.of() : principal.roles();
    }

    /** userId đã bỏ khoảng trắng; thiếu / rỗng -> 401 error.unauthorized. */
    public static String requireUser(String userId) {
        String uid = userId == null ? "" : userId.trim();
        if (uid.isEmpty()) {
            throw AppException.unauthorized("error.unauthorized");
        }
        return uid;
    }

    /** true nếu danh sách vai trò có {@code role} (chấp nhận cả dạng "ROLE_ADMIN", không phân biệt hoa thường). */
    public static boolean hasRole(Collection<String> roles, String role) {
        if (roles == null || roles.isEmpty()) {
            return false;
        }
        return roles.stream()
                .filter(r -> r != null && !r.isBlank())
                .map(String::trim)
                .map(r -> r.regionMatches(true, 0, ROLE_PREFIX, 0, ROLE_PREFIX.length()) ? r.substring(ROLE_PREFIX.length()) : r)
                .anyMatch(role::equalsIgnoreCase);
    }

    /** Thiếu userId -> 401 error.unauthorized; không có vai trò {@code role} -> 403 error.forbidden. Trả userId. */
    public static String requireRole(String userId, Collection<String> roles, String role) {
        String uid = requireUser(userId);
        if (!hasRole(roles, role)) {
            throw AppException.unauthorized("error.forbidden");
        }
        return uid;
    }
}
