package com.weather.service2.dto.response;

import java.time.Instant;

/** Một mục lịch sử địa điểm xem gần đây (UC2.2); query = từ khóa đã gõ (mục không qua tìm kiếm: tên địa điểm). */
public record RecentLocationItem(
        String locationId,
        String name,
        String fullName,
        String level,
        String parentId,
        Double lat,
        Double lon,
        Instant searchedAt,
        String query) {
}
