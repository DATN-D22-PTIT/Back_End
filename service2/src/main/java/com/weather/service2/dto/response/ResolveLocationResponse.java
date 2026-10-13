package com.weather.service2.dto.response;

/** Kết quả UC2.1: chuyển toạ độ / vị trí mặc định thành một địa điểm hành chính. */
public record ResolveLocationResponse(
        String locationId,
        String name,
        String fullName,
        String level,
        String parentId,
        Double lat,
        Double lon,
        String source,
        String matchedBy) {
}
