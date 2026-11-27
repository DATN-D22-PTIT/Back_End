package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.List;

/** Baseline theo giờ của một tỉnh (GET /simulation/baseline). */
public record BaselineRegionResponse(String regionCode, String regionName, List<Hour> hours) {

    /** source: FORECAST | FORECAST_ARCHIVE | OBSERVED | null (không có số liệu, mọi chỉ số null). */
    public record Hour(Instant time, String source, Double temp, Double humidity, Double precipitation, Double windSpeed,
                       Double windDirection, Double pressure, Double cloudCover) {
    }
}
