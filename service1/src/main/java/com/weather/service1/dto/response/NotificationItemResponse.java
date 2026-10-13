package com.weather.service1.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.NotificationType;

/**
 * Một thông báo của người dùng (phần tử của GET /api/v1/notifications, kết quả của POST /{id}/read). id = _id của sự kiện
 * (notification_events), dùng cho /{id}/read và DELETE /{id}; title / content đã dịch theo Accept-Language (thông báo hệ thống:
 * nguyên văn của quản trị viên); regionCode / regionName / link null khi không theo tỉnh; createdAt ISO-8601 +07:00.
 */
@JsonPropertyOrder({"id", "type", "severity", "title", "content", "regionCode", "regionName", "link", "createdAt", "isRead"})
public record NotificationItemResponse(String id, NotificationType type, AdvisoryLevel severity, String title, String content,
                                       String regionCode, String regionName, String link, String createdAt,
                                       @JsonProperty("isRead") boolean isRead) {
}
