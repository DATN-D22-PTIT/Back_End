package com.weather.service1.dto.response;

import com.weather.service1.model.AirQualityLevel;

import java.util.List;

/**
 * Chất lượng không khí của một tỉnh tại tâm tỉnh (GET /api/v1/map/air-quality/{regionCode}?hours=). generatedAt = lúc lấy dữ
 * liệu từ nguồn; stale = Open-Meteo đang lỗi nên trả bản cũ (cũ hơn app.air-quality.cache-ttl). Thời gian ISO-8601 giờ Việt Nam.
 * aqi theo thang US AQI (EPA), level là mã cố định, levelLabel đã dịch theo Accept-Language; nồng độ µg/m³ (kể cả CO).
 * current null khi nguồn không có mốc nào có dữ liệu.
 */
public record AirQualityResponse(String regionCode, String regionName, String generatedAt, String source, boolean stale,
                                 Current current, List<Hour> hourly) {

    /**
     * Mốc giờ hiện tại (hoặc mốc gần nhất có dữ liệu). dominantPollutant: pm2_5, pm10, ozone, nitrogen_dioxide, sulphur_dioxide,
     * carbon_monoxide (chất có chỉ số US AQI thành phần lớn nhất).
     */
    public record Current(String time, Integer aqi, AirQualityLevel level, String levelLabel, String dominantPollutant,
                          Double pm25, Double pm10, Double o3, Double no2, Double so2, Double co, Double dust,
                          Double uvIndex) {
    }

    /** Một giờ từ giờ hiện tại (hours giờ). */
    public record Hour(String time, Integer aqi, AirQualityLevel level, Double pm25, Double pm10, Double o3, Double uvIndex) {
    }
}
