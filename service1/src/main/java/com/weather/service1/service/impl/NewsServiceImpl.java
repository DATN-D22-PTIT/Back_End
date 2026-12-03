package com.weather.service1.service.impl;

import com.weather.service1.client.NewsFeedClient;
import com.weather.service1.config.AppProperties;
import com.weather.service1.dto.response.NewsListResponse;
import com.weather.service1.mapper.NewsMapper;
import com.weather.service1.model.NewsArticle;
import com.weather.service1.repository.NewsArticleRepository;
import com.weather.service1.service.NewsService;
import com.weather.service1.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tin thời tiết: job đọc từng RSS trong app.news.feeds bằng {@link NewsFeedClient}; kênh có filter-by-keyword chỉ giữ bài có
 * tiêu đề chứa một từ khóa app.news.keywords (so khớp CÓ dấu theo ranh giới từ, vì bỏ dấu thì "bão" trùng "bảo"; danh sách từ
 * khóa là lựa chọn của nhóm, có thể sót / thừa bài). Bài cũ hơn app.news.retention bị bỏ qua, TTL xóa bài quá hạn. Một kênh lỗi không làm hỏng kênh khác.
 * API đọc MongoDB.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NewsServiceImpl implements NewsService {

    private final NewsFeedClient client;
    private final NewsArticleRepository repository;
    private final NewsMapper mapper;
    private final AppProperties props;

    private final AtomicBoolean running = new AtomicBoolean();

    @Override
    public NewsListResponse weather(Integer limit) {
        AppProperties.NewsProps news = props.getNews();
        int max = Math.max(1, news.getMaxItems());
        int size = limit == null ? max : Math.min(max, Math.max(1, limit));
        List<NewsArticle> articles = repository.findAllByOrderByPublishedAtDesc(PageRequest.of(0, size));
        Instant fetchedAt = articles.stream().map(NewsArticle::getFetchedAt).filter(Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
        List<String> sources = news.getFeeds().stream().map(AppProperties.NewsFeed::getSource).distinct().toList();
        return new NewsListResponse(TimeUtils.iso(fetchedAt), sources,
                articles.stream().map(a -> mapper.toResponse(a, news.isShowImages())).toList());
    }

    @Override
    public int runRefreshJob() {
        if (!running.compareAndSet(false, true)) {
            return -1;
        }
        try {
            AppProperties.NewsProps news = props.getNews();
            Instant now = Instant.now();
            Instant oldest = now.minus(news.getRetention());
            List<String> keywords = news.getKeywords().stream().map(NewsServiceImpl::words).filter(k -> !k.isEmpty()).toList();
            List<NewsArticle> docs = new ArrayList<>();
            for (AppProperties.NewsFeed feed : news.getFeeds()) {
                try {
                    for (NewsFeedClient.Item item : client.fetch(feed.getUrl())) {
                        Instant published = item.publishedAt() == null ? now : item.publishedAt();
                        if (published.isBefore(oldest) || (feed.isFilterByKeyword() && !matches(item.title(), keywords))) {
                            continue;
                        }
                        docs.add(NewsArticle.builder()
                                .id(UUID.nameUUIDFromBytes(item.link().getBytes(StandardCharsets.UTF_8)).toString())
                                .source(feed.getSource())
                                .title(item.title())
                                .summary(item.summary())
                                .link(item.link())
                                .imageUrl(item.imageUrl())
                                .publishedAt(published)
                                .fetchedAt(now)
                                .build());
                    }
                } catch (RuntimeException e) {
                    log.warn("Không đọc được RSS {} ({}): {}", feed.getSource(), feed.getUrl(), e.getMessage());
                }
            }
            repository.saveAll(docs);
            log.info("Tin thời tiết: lưu {} bài từ {} kênh RSS", docs.size(), news.getFeeds().size());
            return docs.size();
        } finally {
            running.set(false);
        }
    }

    /** Tiêu đề chứa (có dấu, theo ranh giới từ) một trong các từ khóa đã chuẩn hóa. */
    private static boolean matches(String title, List<String> keywords) {
        String t = " " + words(title) + " ";
        return keywords.stream().anyMatch(k -> t.contains(" " + k + " "));
    }

    /** Chữ thường, giữ dấu (NFC), chỉ còn chữ và số cách nhau một khoảng trắng. */
    private static String words(String s) {
        return s == null ? "" : Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }
}
