package com.weather.service1.dto.response;

import com.weather.service1.model.WeatherMetrics;

import java.util.List;

/** Toàn bộ chỉ số hiện tại của 34 tỉnh (GET /api/v1/map/weather/all). */
public record AllValuesResponse(String observedAt, boolean stale, String source, List<CodeMetrics> values) {

    /** Chỉ số thời tiết của một mã vùng. */
    public record CodeMetrics(String code, WeatherMetrics metrics) {
    }
}
