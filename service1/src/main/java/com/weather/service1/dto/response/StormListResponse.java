package com.weather.service1.dto.response;

import java.util.List;

/**
 * Bão / áp thấp nhiệt đới còn hoạt động hoặc tan trong {@code days} ngày qua, có đường đi qua khu vực 95-140°E, 0-30°N
 * (GET /api/v1/map/storms): generatedAt = lượt lấy GDACS mới nhất (ISO +07:00), source = "GDACS (EC-JRC/UN)".
 */
public record StormListResponse(String generatedAt, String source, List<StormResponse> storms) {
}
