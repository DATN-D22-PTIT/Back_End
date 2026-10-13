package com.weather.service1.dto.response;

import java.util.List;

/**
 * Trang thông báo của người dùng (GET /api/v1/notifications): mới nhất trước; unreadCount = mọi thông báo chưa đọc (không theo
 * bộ lọc), total = số thông báo khớp bộ lọc.
 */
public record NotificationListResponse(List<NotificationItemResponse> items, long unreadCount, int page, int size, long total) {
}
