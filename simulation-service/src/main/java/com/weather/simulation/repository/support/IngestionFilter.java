package com.weather.simulation.repository.support;

import java.time.Instant;
import java.util.List;

/**
 * Điều kiện lọc raw_weather_ingestions (null / rỗng = không lọc theo trường đó); khoảng thời gian theo collectedAt [from, to).
 */
public record IngestionFilter(Instant from, Instant to, List<String> regionCodes, String sourceCode, String status,
                              String dataType) {
}
