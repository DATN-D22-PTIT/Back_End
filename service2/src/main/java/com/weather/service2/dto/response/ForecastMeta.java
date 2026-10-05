package com.weather.service2.dto.response;

import java.util.List;

/**
 * Meta chung trong {@code data.meta} (envelope dùng commons ApiResponse). Trường không dùng để null.
 * warnings dùng các mã như "NO_DATA", "FORECAST_RANGE_LIMITED", "NO_COMPARISON_DATA".
 */
public record ForecastMeta(
        Integer requestedHours,
        Integer returnedHours,
        Integer requestedDays,
        Integer availableDays,
        List<String> warnings,
        Boolean stale) {

    public static ForecastMeta hours(int requested, int returned, boolean stale) {
        return new ForecastMeta(requested, returned, null, null, List.of(), stale ? Boolean.TRUE : null);
    }

    public static ForecastMeta hours(int requested, int returned, List<String> warnings) {
        return new ForecastMeta(requested, returned, null, null, warnings, null);
    }

    public static ForecastMeta days(int requested, int available, List<String> warnings, boolean stale) {
        return new ForecastMeta(null, null, requested, available, warnings, stale ? Boolean.TRUE : null);
    }
}
