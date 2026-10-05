package com.weather.service2.dto.response;

import java.util.List;

/** UC2.3: dự báo theo giờ trong ngày. */
public record HourlyForecastResponse(
        String locationId,
        String timezone,
        String generatedAt,
        String modelVersionId,
        String source,
        List<HourlyItem> items,
        ForecastMeta meta) {

    public record HourlyItem(
            String time,
            Double temperature,
            Double feelsLike,
            Double humidity,
            Double precipitationMm,
            Double precipitationProbability,
            Double cloudCover,
            Double windSpeed,
            Double windDirection,
            Double pressure,
            Double uvIndex,
            Double visibility,
            ConditionRef condition,
            boolean isCurrent,
            Boolean isDay) {
    }
}
