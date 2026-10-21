package com.weather.simulation.model;

import java.time.Instant;

/**
 * Baseline của một tỉnh tại một giờ (không phải document riêng: được gửi ai-engine và chép vào simulation_results).
 * source: FORECAST | FORECAST_ARCHIVE | OBSERVED | null (không có số liệu, metrics rỗng).
 */
public record BaselinePoint(Instant time, String source, MetricValues metrics) {
}
