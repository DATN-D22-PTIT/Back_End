package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Thống kê dữ liệu thu thập (UC5.1): tổng, theo trạng thái, theo nguồn. */
public record IngestionSummaryResponse(long total, Map<String, Long> byStatus, List<SourceSummary> bySource) {

    public record SourceSummary(String sourceCode, String sourceName, long total, long failed, Instant lastCollectedAt) {
    }
}
