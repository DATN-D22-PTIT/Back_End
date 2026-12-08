package com.weather.service1.model;

/**
 * Mức chất lượng không khí theo thang US AQI (tên mức của US EPA / AirNow, không phải VN_AQI), theo thứ tự tăng dần mức độ (trường level của API, mã cố định). Ngưỡng ở
 * app.air-quality.levels.*; nhãn dịch theo khóa i18n {@code airQuality.level.<key>}.
 */
public enum AirQualityLevel {
    /** 0–50: Good. */
    GOOD("good"),
    /** 51–100: Moderate. */
    MODERATE("moderate"),
    /** 101–150: Unhealthy for Sensitive Groups. */
    UNHEALTHY_SENSITIVE("unhealthySensitive"),
    /** 151–200: Unhealthy. */
    UNHEALTHY("unhealthy"),
    /** 201–300: Very Unhealthy. */
    VERY_UNHEALTHY("veryUnhealthy"),
    /** Từ 301: Hazardous. */
    HAZARDOUS("hazardous");

    private final String key;

    AirQualityLevel(String key) {
        this.key = key;
    }

    /** Khóa i18n của nhãn mức. */
    public String labelKey() {
        return "airQuality.level." + key;
    }
}
