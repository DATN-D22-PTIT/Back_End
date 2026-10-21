package com.weather.simulation.service;

import com.weather.simulation.dto.response.ObservationResponse;
import com.weather.simulation.dto.response.PageResponse;

import java.time.Instant;

/** Tra cứu quan trắc (UC5.2): đọc observed_weather_history. */
public interface ObservationService {

    /**
     * Quan trắc theo vùng (null = mọi vùng), độ chi tiết HOURLY | DAILY (null = HOURLY), khoảng [from, to) (to null = hiện tại,
     * from null = to − app.data.observation-default-range; tối đa app.data.observation-max-range-days ngày), sắp theo thời
     * điểm (sort "desc" = mới nhất trước, mặc định tăng dần).
     */
    PageResponse<ObservationResponse> list(String regionCode, Instant from, Instant to, String granularity, String sort,
                                           Integer page, Integer size);
}
