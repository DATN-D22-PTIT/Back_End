package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.List;

/** Chuỗi kết quả theo giờ của một tỉnh (GET /sessions/{id}/results/{regionCode}). */
public record RegionSeriesResponse(String regionCode, String regionName, List<Hour> hours) {

    public record Hour(Instant time, MetricsResponse baseline, MetricsResponse predicted, String baselineSource,
                       MetricsResponse replay) {
    }
}
