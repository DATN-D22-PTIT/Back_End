package com.weather.service1.dto.response;

import java.util.List;

/**
 * Tin thời tiết từ báo điện tử (GET /api/v1/news/weather): bài mới nhất trước; sources = các báo đang theo dõi;
 * fetchedAt = lượt đọc RSS gần nhất (ISO +07:00, null khi chưa có bài).
 */
public record NewsListResponse(String fetchedAt, List<String> sources, List<NewsArticleResponse> items) {
}
