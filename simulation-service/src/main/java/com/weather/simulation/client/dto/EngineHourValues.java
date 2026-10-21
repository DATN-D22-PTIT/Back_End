package com.weather.simulation.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/** Sáu chỉ số của một giờ trong request / response của ai-engine (null = thiếu số liệu). */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EngineHourValues(Instant time, Double temp, Double humidity, Double precipitation, Double windSpeed,
                               Double pressure, Double cloudCover) {
}
