package com.weather.simulation.repository.support;

import java.time.Instant;

/** Lượt thu thập gần nhất của một nguồn. */
public record LastIngestion(String sourceCode, Instant collectedAt, String status) {
}
