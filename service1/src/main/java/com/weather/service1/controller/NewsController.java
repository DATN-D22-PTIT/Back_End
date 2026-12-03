package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.response.NewsListResponse;
import com.weather.service1.service.NewsService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tin thời tiết từ báo điện tử (public): tiêu đề, mô tả ngắn, ảnh do RSS cung cấp và đường dẫn bài gốc. */
@RestController
@RequestMapping(ApiPaths.NEWS)
@RequiredArgsConstructor
public class NewsController {

    private final NewsService newsService;

    /** Bài mới nhất trước (limit mặc định app.news.max-items). */
    @GetMapping(ApiPaths.NEWS_WEATHER)
    public ApiResponse<NewsListResponse> weather(@RequestParam(required = false) Integer limit) {
        return ApiResponse.ok(newsService.weather(limit));
    }
}
