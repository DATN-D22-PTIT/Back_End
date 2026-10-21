package com.weather.simulation.service;

import com.weather.simulation.dto.response.IngestionResponse;
import com.weather.simulation.dto.response.IngestionSummaryResponse;
import com.weather.simulation.dto.response.PageResponse;

import java.time.Instant;

/** Theo dõi dữ liệu thu thập (UC5.1 / UC5.2): đọc raw_weather_ingestions. */
public interface IngestionService {

    /** Các lượt thu thập theo bộ lọc (null = không lọc; khoảng collectedAt [from, to)), mới nhất trước. */
    PageResponse<IngestionResponse> list(Instant from, Instant to, String regionCode, String sourceCode, String status,
                                         String dataType, Integer page, Integer size);

    /** Thống kê trong [from, to) (null = không giới hạn): tổng, theo trạng thái, theo nguồn. */
    IngestionSummaryResponse summary(Instant from, Instant to);
}
