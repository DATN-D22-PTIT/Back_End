package com.weather.simulation.repository;

import com.weather.simulation.model.HourlyForecast;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

public interface HourlyForecastRepositoryCustom {

    /**
     * Mốc dự báo của các vùng trong [from, to) của một nguồn, sắp theo vùng, thời điểm tăng dần rồi issuedAt giảm dần
     * (phần tử đầu của mỗi (vùng, thời điểm) là lượt phát hành mới nhất). Chỉ đọc sáu chỉ số mô phỏng.
     */
    List<HourlyForecast> findRange(Collection<String> regionCodes, Instant from, Instant to,
                                   String sourceType, String sourceCode);
}
