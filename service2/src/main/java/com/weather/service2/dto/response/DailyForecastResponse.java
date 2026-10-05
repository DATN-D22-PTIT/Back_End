package com.weather.service2.dto.response;

import java.util.List;

/** UC2.4: dự báo 7 hoặc 10 ngày. */
public record DailyForecastResponse(
        String locationId,
        String generatedAt,
        String modelVersionId,
        String source,
        List<DailyItem> items,
        ForecastMeta meta) {

    public record DailyItem(
            String date,
            ConditionRef condition,
            Double tempMax,
            Double tempMin,
            Double precipitationProbability,
            Double humidityAvg,
            Double windSpeedAvg,
            Double windDirectionDominant,
            Double confidence) {
    }
}
