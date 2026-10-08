package com.weather.service1.model;

/**
 * Mức chất lượng không khí theo thang US AQI (EPA), theo thứ tự tăng dần mức độ (trường level của API, mã cố định). Ngưỡng ở
 * app.air-quality.levels.*; nhãn dịch theo khóa i18n {@code airQuality.level.<key>}.
 */
public enum AirQualityLevel {
    /** 0–50: Tốt. */
    GOOD("good"),
    /** 51–100: Trung bình. */
    MODERATE("moderate"),
    /** 101–150: Kém (ảnh hưởng nhóm nhạy cảm). */
    UNHEALTHY_SENSITIVE("unhealthySensitive"),
    /** 151–200: Xấu. */
    UNHEALTHY("unhealthy"),
    /** 201–300: Rất xấu. */
    VERY_UNHEALTHY("veryUnhealthy"),
    /** Trên 300: Nguy hại. */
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
