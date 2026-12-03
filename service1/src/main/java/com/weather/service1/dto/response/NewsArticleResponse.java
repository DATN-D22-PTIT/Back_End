package com.weather.service1.dto.response;

/**
 * Một bài báo thời tiết: source = tên báo, link = bài gốc, imageUrl = ảnh thu nhỏ do RSS cung cấp (null khi không có hoặc
 * app.news.show-images = false), publishedAt ISO-8601 +07:00.
 */
public record NewsArticleResponse(String id, String source, String title, String summary, String link, String imageUrl,
                                  String publishedAt) {
}
