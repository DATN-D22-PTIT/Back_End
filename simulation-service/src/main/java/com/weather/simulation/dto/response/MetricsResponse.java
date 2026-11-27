package com.weather.simulation.dto.response;

/** Sáu chỉ số của một giờ (°C, %, mm/h, m/s, hPa, %) kèm hướng gió (độ 0..360); null = thiếu số liệu. */
public record MetricsResponse(Double temp, Double humidity, Double precipitation, Double windSpeed,
                              Double windDirection, Double pressure, Double cloudCover) {
}
