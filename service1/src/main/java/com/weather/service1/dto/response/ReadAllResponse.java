package com.weather.service1.dto.response;

/** Kết quả đánh dấu tất cả đã đọc (POST /api/v1/notifications/read-all): số thông báo vừa chuyển sang đã đọc. */
public record ReadAllResponse(long updated) {
}
