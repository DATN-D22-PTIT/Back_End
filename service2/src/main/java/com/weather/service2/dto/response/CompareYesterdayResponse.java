package com.weather.service2.dto.response;

import java.util.List;

/** UC2.5: đối chiếu hôm nay với hôm qua. */
public record CompareYesterdayResponse(
        String locationId,
        String yesterdayDate,
        String todayDate,
        String todayBasis,
        boolean available,
        Double stationDistanceKm,
        List<MetricComparison> metrics,
        ForecastMeta meta) {

    public record MetricComparison(
            String metric,
            String unit,
            Double yesterday,
            Double today,
            Double delta,
            String trend) {
    }
}
