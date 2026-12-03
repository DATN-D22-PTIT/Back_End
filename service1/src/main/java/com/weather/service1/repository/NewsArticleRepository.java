package com.weather.service1.repository;

import com.weather.service1.model.NewsArticle;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

/** Truy cập news_articles. */
public interface NewsArticleRepository extends MongoRepository<NewsArticle, String> {

    /** Bài mới nhất trước. */
    List<NewsArticle> findAllByOrderByPublishedAtDesc(Pageable pageable);
}
