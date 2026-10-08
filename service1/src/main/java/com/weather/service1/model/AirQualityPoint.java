package com.weather.service1.model;

import java.time.Instant;

/**
 * Chất lượng không khí của một mốc giờ tại tâm tỉnh (không phải @Document; phần tử JSON của {@link AirQualitySeries} trên
 * Hazelcast air-quality). aqi = US AQI (EPA); dominantPollutant = chất có chỉ số US AQI thành phần lớn nhất, mã theo tên biến
 * Open-Meteo: pm2_5, pm10, ozone, nitrogen_dioxide, sulphur_dioxide, carbon_monoxide (null khi nguồn không có chỉ số thành
 * phần). Nồng độ µg/m³ đúng như Open-Meteo trả (kể cả CO); uvIndex không đơn vị. Giá trị nguồn không có là null.
 */
public record AirQualityPoint(Instant time, Integer aqi, String dominantPollutant, Double pm25, Double pm10, Double o3,
                              Double no2, Double so2, Double co, Double dust, Double uvIndex) {

    /** Có ít nhất một giá trị (Open-Meteo trả null cho các giờ ngoài khung dự báo của CAMS). */
    public boolean hasData() {
        return aqi != null || pm25 != null || pm10 != null || o3 != null || no2 != null || so2 != null || co != null
                || dust != null || uvIndex != null;
    }
}
