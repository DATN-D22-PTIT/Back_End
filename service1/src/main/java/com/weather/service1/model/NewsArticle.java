package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;

/**
 * Một bài báo điện tử về thời tiết đọc từ RSS (collection news_articles, _id = UUID tên-dựa-trên đường dẫn bài). Chỉ lưu những
 * gì RSS cung cấp (tiêu đề, mô tả ngắn, ảnh thu nhỏ, đường dẫn), không lưu toàn văn; người đọc bấm sang trang báo gốc.
 * <p>Index: ttl_news_published (publishedAt; phục vụ cả sắp xếp mới nhất trước).
 */
@Document(collection = MongoCollections.NEWS_ARTICLES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NewsArticle {

    @MongoId(FieldType.STRING)
    private String id;

    /** Tên nguồn hiển thị (app.news.feeds[].source), vd. "VOH". */
    private String source;

    private String title;

    /** Mô tả ngắn trong RSS (đã bỏ thẻ HTML); có thể null. */
    private String summary;

    /** Đường dẫn bài gốc (http/https). */
    private String link;

    /** Ảnh thu nhỏ do RSS cung cấp (http/https); có thể null. */
    private String imageUrl;

    private Instant publishedAt;

    /** Lượt đọc RSS gần nhất thấy bài này. */
    private Instant fetchedAt;
}
