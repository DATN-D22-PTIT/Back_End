package com.weather.simulation.dto.response;

/** Sáu chỉ số của một giờ (°C, %, mm/h, m/s, hPa, %); null = thiếu số liệu. */
public record MetricsResponse(Double temp, Double humidity, Double precipitation, Double windSpeed, Double pressure,
                              Double cloudCover) {
}
