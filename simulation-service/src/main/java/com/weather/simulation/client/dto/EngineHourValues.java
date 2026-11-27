package com.weather.simulation.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/** Sáu chỉ số (+ hướng gió tùy chọn, độ 0..360) của một giờ trong request / response của ai-engine (null = thiếu). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineHourValues(Instant time, Double temp, Double humidity, Double precipitation, Double windSpeed,
                               Double windDirection, Double pressure, Double cloudCover) {
}
