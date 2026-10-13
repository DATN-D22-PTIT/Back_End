package com.weather.authen.dto.response;

import java.util.Map;

/**
 * Thống kê người dùng. {@code byRole} có đủ khóa USER, RESEARCHER, ADMIN; {@code byStatus} có đủ ACTIVE, LOCKED.
 * {@code newLast7Days}: tạo trong app.admin.new-users-window; {@code activeLast24h}: đăng nhập trong
 * app.admin.active-users-window.
 */
public record AdminStatsResponse(
        long total,
        Map<String, Long> byRole,
        Map<String, Long> byStatus,
        long newLast7Days,
        long activeLast24h
) {
}
