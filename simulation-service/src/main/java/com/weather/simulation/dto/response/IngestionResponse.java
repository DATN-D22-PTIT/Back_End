package com.weather.simulation.dto.response;

import java.time.Instant;

/** Một lượt thu thập dữ liệu (UC5.1). */
public record IngestionResponse(String id, String sourceCode, String sourceName, String dataType, String regionCode,
                                String regionName, Instant collectedAt, String status, Instant processedAt,
                                String errorMessage, String dataPath) {
}
