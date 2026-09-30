package com.weather.service1.weather.client;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.bson.Document;

/**
 * Bộ chỉ số thời tiết hiện tại (tên trường theo hợp đồng METRICS của weather_db).
 * windSpeed / windGusts: km/h; precipitation: mm; precipitationProbability, humidity, cloudCover: %.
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

    public Document toDocument() {
        Document d = new Document();
        put(d, "temp", temp);
        put(d, "feelsLike", feelsLike);
        put(d, "humidity", humidity);
        put(d, "cloudCover", cloudCover);
        put(d, "windSpeed", windSpeed);
        put(d, "windDirection", windDirection);
        put(d, "windGusts", windGusts);
        put(d, "precipitation", precipitation);
        put(d, "precipitationProbability", precipitationProbability);
        if (weatherCode != null) {
            d.put("weatherCode", weatherCode);
        }
        if (isDay != null) {
            d.put("isDay", isDay);
        }
        return d;
    }

    public static WeatherMetrics fromDocument(Document d) {
        if (d == null) {
            return null;
        }
        Object isDay = d.get("isDay");
        return new WeatherMetrics(dbl(d, "temp"), dbl(d, "feelsLike"), dbl(d, "humidity"), dbl(d, "cloudCover"),
                dbl(d, "windSpeed"), dbl(d, "windDirection"), dbl(d, "windGusts"), dbl(d, "precipitation"),
                dbl(d, "precipitationProbability"),
                d.get("weatherCode") instanceof Number n ? n.intValue() : null,
                isDay instanceof Boolean b ? b : isDay instanceof Number n ? n.intValue() != 0 : null);
    }

    private static Double dbl(Document d, String key) {
        return d.get(key) instanceof Number n ? n.doubleValue() : null;
    }

    private static void put(Document d, String key, Double value) {
        if (value != null) {
            d.put(key, value);
        }
    }
}
