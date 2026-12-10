package com.weather.simulation.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/** Một đợt thời tiết có thật ai-engine mô phỏng được (GET /v1/events). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineEvent(String id, String type, Instant start, int hours, String source) {
}
