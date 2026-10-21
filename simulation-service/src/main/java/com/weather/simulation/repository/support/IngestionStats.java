package com.weather.simulation.repository.support;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Thống kê raw_weather_ingestions trong một khoảng: tổng, theo trạng thái, theo nguồn. */
public record IngestionStats(long total, Map<String, Long> byStatus, List<SourceStat> bySource) {

    /** Theo nguồn: tổng số lượt, số lượt FAILED, lần thu thập gần nhất. */
    public record SourceStat(String sourceCode, long total, long failed, Instant lastCollectedAt) {
    }
}
