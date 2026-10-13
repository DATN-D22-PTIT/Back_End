package com.weather.service1.dto.response;

import java.util.List;

/**
 * Cảnh báo đang hiệu lực trong horizonHours giờ tới của 34 tỉnh (GET /api/v1/map/advisories), sắp theo level giảm dần rồi
 * from. issuedAt = lượt phát hành dự báo mới nhất (null khi chưa có dữ liệu).
 */
public record AdvisoryListResponse(String issuedAt, int horizonHours, List<AdvisoryItemResponse> items) {
}
