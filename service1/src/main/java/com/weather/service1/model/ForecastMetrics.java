package com.weather.service1.model;

/**
 * Chỉ số dự báo của một giờ (sub-document {@code metrics} của hourly_forecasts). Tên trường theo hợp đồng METRICS của
 * weather_db (temp, feelsLike, humidity, windSpeed, windGusts, precipitation, weatherCode); dewPoint, precipitationProbability,
 * visibility là trường thêm (validator cho phép). temp / feelsLike / dewPoint: °C; humidity, precipitationProbability: %;
 * windSpeed / windGusts: km/h; precipitation: mm của giờ trước mốc forecastTime; visibility: m.
 * Spring bỏ qua giá trị null khi ghi.
 */
public record ForecastMetrics(Double temp, Double feelsLike, Double humidity, Double dewPoint, Double windSpeed,
                              Double windGusts, Double precipitation, Double precipitationProbability, Double visibility,
                              Integer weatherCode) {
}
