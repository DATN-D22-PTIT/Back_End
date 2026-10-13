package com.weather.service1.dto.response;

import com.weather.service1.model.AdvisoryLevel;

import java.util.List;

/** Thông báo hệ thống đã gửi (GET /api/v1/notifications/broadcasts), mới nhất trước. */
public record BroadcastListResponse(List<Item> items, int page, int size, long total) {

    /** Một thông báo hệ thống: nội dung nguyên văn, createdBy = userId của quản trị viên, thời gian ISO-8601 +07:00. */
    public record Item(String id, String title, String content, AdvisoryLevel severity, String link, String createdAt,
                       String expiresAt, String createdBy) {
    }
}
