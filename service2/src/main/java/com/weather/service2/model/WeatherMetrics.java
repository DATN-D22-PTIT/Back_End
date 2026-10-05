package com.weather.service2.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Bộ chỉ số thời tiết nhúng trong document (khớp object {@code metrics} của validator weather_db).
 * Đơn vị chuẩn: °C, %, hPa, m/s, mm, m, độ. Chỉ số thiếu -> null (không thay bằng 0).
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WeatherMetrics(
        Double temp,
        Double feelsLike,
        Double humidity,
        Double cloudCover,
        Double windSpeed,
        Double windDirection,
        Double windGusts,
        Double precipitation,
        Double rain,
        Double precipitationProbability,
        Double pressure,
        Double uvIndex,
        Double visibility,
        Integer weatherCode,
        Boolean isDay) {
}
