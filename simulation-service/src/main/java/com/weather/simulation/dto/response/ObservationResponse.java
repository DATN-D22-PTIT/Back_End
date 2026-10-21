package com.weather.simulation.dto.response;

import java.time.Instant;

/** Một bản ghi quan trắc (UC5.2); đơn vị như observed_weather_history (gió m/s). */
public record ObservationResponse(Instant observedAt, String regionCode, String regionName, String granularity,
                                  String sourceCode, Double temp, Double humidity, Double precipitation, Double windSpeed,
                                  Double pressure, Double cloudCover) {
}
