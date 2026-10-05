package com.weather.service2.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/** Chỉ số tổng hợp theo ngày, lưu trong {@code metrics} của daily_forecasts (trường mở rộng của METRICS). */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record DailyMetrics(
        Double tempMax,
        Double tempMin,
        Double precipitationProbability,
        Double humidityAvg,
        Double windSpeedAvg,
        Double windDirectionDominant,
        Double uvIndexMax,
        Double precipitationSum,
        Integer weatherCode,
        Double confidence) {
}
