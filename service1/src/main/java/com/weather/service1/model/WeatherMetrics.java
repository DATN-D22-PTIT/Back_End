package com.weather.service1.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.data.annotation.PersistenceCreator;

/**
 * Bộ chỉ số thời tiết hiện tại / theo giờ (tên trường theo hợp đồng METRICS của weather_db).
 * windSpeed / windGusts: km/h; precipitation: mm; precipitationProbability, humidity, cloudCover: %; dewPoint: °C;
 * pressure: hPa (mực nước biển, pressure_msl); visibility: km; uvIndex: chỉ số UV; cape: J/kg.
 * <p>Là sub-document {@code metrics} của region_weather_current / weather_grid_data / weather_grid_forecast (Spring ghi theo
 * thứ tự component, bỏ qua giá trị null) và cũng là JSON trả về / lưu Hazelcast. isDay lưu dạng số 0/1 vẫn đọc được (xem
 * {@code MongoConfig}). Job tỉnh 15 phút chỉ có 10 biến (dewPoint / pressure / visibility / uvIndex / cape = null); dự báo
 * lưới có đủ 16 biến.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WeatherMetrics(Double temp, Double feelsLike, Double humidity, Double cloudCover, Double windSpeed,
                             Double windDirection, Double windGusts, Double precipitation,
                             Double precipitationProbability, Integer weatherCode, Boolean isDay,
                             Double dewPoint, Double pressure, Double visibility, Double uvIndex, Double cape) {

    /** Constructor chuẩn: Spring Data / Jackson luôn dùng constructor này (record có thêm constructor phụ bên dưới). */
    @PersistenceCreator
    @JsonCreator
    public WeatherMetrics {
    }

    /** Chỉ số của job tỉnh 15 phút (thời tiết hiện tại, 10 biến Open-Meteo + feelsLike tính được). */
    public WeatherMetrics(Double temp, Double feelsLike, Double humidity, Double cloudCover, Double windSpeed,
                          Double windDirection, Double windGusts, Double precipitation,
                          Double precipitationProbability, Integer weatherCode, Boolean isDay) {
        this(temp, feelsLike, humidity, cloudCover, windSpeed, windDirection, windGusts, precipitation,
                precipitationProbability, weatherCode, isDay, null, null, null, null, null);
    }

    /** Giá trị theo metricField của lớp bản đồ (temp, cloudCover, windSpeed, precipitation, pressure, cape...). */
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
            case "dewPoint" -> dewPoint;
            case "pressure" -> pressure;
            case "visibility" -> visibility;
            case "uvIndex" -> uvIndex;
            case "cape" -> cape;
            default -> null;
        };
    }
}
