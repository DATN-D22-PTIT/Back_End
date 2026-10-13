package com.weather.service1.model;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * Chỉ số dự báo của một giờ dùng cho luật cảnh báo (lấy từ service2 GET /api/v1/forecast/hourly). Tên trường theo hợp đồng
 * METRICS của weather_db (temp, feelsLike, humidity, windSpeed, windGusts, precipitation, weatherCode); dewPoint,
 * precipitationProbability, visibility, cape, snowfall, thunderRisk, isDay là trường thêm. temp / feelsLike / dewPoint: °C;
 * humidity, precipitationProbability: %; windSpeed / windGusts: km/h; precipitation: mm của giờ trước mốc forecastTime;
 * visibility: m; cape: J/kg; snowfall: cm; thunderRisk: mức nguy cơ dông của service2; isDay: ban ngày (null khi thiếu).
 */
public record ForecastMetrics(Double temp, Double feelsLike, Double humidity, Double dewPoint, Double windSpeed,
                              Double windGusts, Double precipitation, Double precipitationProbability, Double visibility,
                              Integer weatherCode, Double cape, Double snowfall, ThunderRisk thunderRisk, Boolean isDay) {

    /** Constructor chuẩn: Jackson luôn dùng constructor này (record có thêm constructor phụ bên dưới). */
    @JsonCreator
    public ForecastMetrics {
    }

    /** Chỉ các trường của luật nắng nóng / rét / mưa / gió / nồm / sương mù (cape, snowfall, thunderRisk, isDay = null). */
    public ForecastMetrics(Double temp, Double feelsLike, Double humidity, Double dewPoint, Double windSpeed,
                           Double windGusts, Double precipitation, Double precipitationProbability, Double visibility,
                           Integer weatherCode) {
        this(temp, feelsLike, humidity, dewPoint, windSpeed, windGusts, precipitation, precipitationProbability, visibility,
                weatherCode, null, null, null, null);
    }
}
