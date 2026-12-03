package com.weather.service1.mapper;

import com.weather.service1.dto.response.NewsArticleResponse;
import com.weather.service1.model.NewsArticle;
import com.weather.service1.util.TimeUtils;
import org.springframework.stereotype.Component;

/** Chuyển {@link NewsArticle} -> DTO (thời gian ISO-8601 +07:00). */
@Component
public class NewsMapper {

    public NewsArticleResponse toResponse(NewsArticle a, boolean showImages) {
        return new NewsArticleResponse(a.getId(), a.getSource(), a.getTitle(), a.getSummary(), a.getLink(),
                showImages ? a.getImageUrl() : null, TimeUtils.iso(a.getPublishedAt()));
    }
}
