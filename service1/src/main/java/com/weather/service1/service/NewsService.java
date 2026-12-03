package com.weather.service1.service;

import com.weather.service1.dto.response.NewsListResponse;

/** Tin thời tiết của báo điện tử, đọc định kỳ từ RSS (app.news.feeds). */
public interface NewsService {

    /**
     * Bài mới nhất trước.
     *
     * @param limit số bài (null: app.news.max-items; giới hạn 1..max-items)
     */
    NewsListResponse weather(Integer limit);

    /**
     * Đọc mọi RSS đã cấu hình, lọc bài thời tiết (kênh có filter-by-keyword) và lưu bài mới / cập nhật bài cũ.
     *
     * @return số bài đã lưu; -1 nếu một lượt khác đang chạy
     */
    int runRefreshJob();
}
