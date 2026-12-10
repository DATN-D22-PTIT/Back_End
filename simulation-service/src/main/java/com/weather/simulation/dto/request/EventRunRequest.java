package com.weather.simulation.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Mô phỏng một đợt thời tiết có thật (POST /simulation/events/{eventId}/runs). strength: độ mạnh của khối không khí phía Bắc
 * so với thực tế, khoảng cho phép ở GET /simulation/events; name: tên kịch bản (bỏ trống = mã đợt + độ mạnh).
 */
public record EventRunRequest(
        @NotNull(message = "{simulation.event.strength.required}")
        Double strength,
        @Size(max = 200, message = "{simulation.name.tooLong}")
        String name,
        String modelVersionId,
        @Size(max = 1000, message = "{simulation.note.tooLong}")
        String note) {
}
