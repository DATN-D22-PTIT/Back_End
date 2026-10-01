package com.weather.service1.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Bộ chỉ số thời tiết hiện tại (tên trường theo hợp đồng METRICS của weather_db).
 * windSpeed / windGusts: km/h; precipitation: mm; precipitationProbability, humidity, cloudCover: %.
 * <p>Là sub-document {@code metrics} của region_weather_current / weather_grid_data (Spring ghi theo thứ tự component,
 * bỏ qua giá trị null) và cũng là JSON trả về / lưu Hazelcast. isDay lưu dạng số 0/1 vẫn đọc được (xem {@code MongoConfig}).
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WeatherMetrics(Double temp, Double feelsLike, Double humidity, Double cloudCover, Double windSpeed,
                             Double windDirection, Double windGusts, Double precipitation,
                             Double precipitationProbability, Integer weatherCode, Boolean isDay) {

    /** Giá trị theo metricField của lớp bản đồ (temp, cloudCover, windSpeed, precipitation...). */
    public Double value(String metricField) {
        return switch (metricField) {
            case "temp" -> temp;
            case "feelsLike" -> feelsLike;
            case "humidity" -> humidity;
            case "cloudCover" -> cloudCover;
            case "windSpeed" -> windSpeed;
            case "windDirection" -> windDirection;
            case "windGusts" -> windGusts;
            case "precipitation", "rain" -> precipitation;
            case "precipitationProbability" -> precipitationProbability;
            case "weatherCode" -> weatherCode == null ? null : weatherCode.doubleValue();
            default -> null;
        };
    }
}
