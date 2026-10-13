package com.weather.service1.dto.response;

/** Thông báo hệ thống vừa gửi (POST /api/v1/notifications/broadcast): id sự kiện, createdAt ISO-8601 +07:00. */
public record BroadcastResponse(String id, String createdAt) {
}
