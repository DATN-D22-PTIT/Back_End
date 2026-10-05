package com.weather.service2.dto.response;

/** Tham chiếu gọn tới một địa điểm hành chính (kết quả tìm kiếm / gần đây). */
public record LocationRef(
        String locationId,
        String name,
        String fullName,
        String level,
        String parentId,
        Double lat,
        Double lon) {
}
