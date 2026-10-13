package com.weather.service1.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * Thông báo hệ thống do quản trị viên gửi tới mọi người dùng (POST /api/v1/notifications/broadcast). Độ dài tiêu đề / nội dung,
 * link (đường dẫn trong FE, bắt đầu bằng "/") và expiresInHours (1 tới app.notification.broadcast.max-expires-in-hours, mặc định
 * default-expires-in-hours) do service kiểm tra theo app.notification.broadcast.*.
 */
public record BroadcastRequest(
        @NotBlank(message = "{notification.broadcast.title.required}")
        String title,

        @NotBlank(message = "{notification.broadcast.content.required}")
        String content,

        @NotNull(message = "{notification.broadcast.severity.invalid}")
        @Pattern(regexp = "INFO|WARNING|DANGER", message = "{notification.broadcast.severity.invalid}")
        String severity,

        String link,

        Integer expiresInHours) {
}
