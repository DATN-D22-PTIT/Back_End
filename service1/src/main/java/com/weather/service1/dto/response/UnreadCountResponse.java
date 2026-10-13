package com.weather.service1.dto.response;

/** Số thông báo chưa đọc (GET /api/v1/notifications/unread-count). */
public record UnreadCountResponse(long unreadCount) {
}
