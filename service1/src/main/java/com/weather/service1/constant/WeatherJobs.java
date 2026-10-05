package com.weather.service1.constant;

/** Tên job nạp thời tiết: khóa job_locks và trường content.job của raw_weather_ingestions. */
public final class WeatherJobs {

    public static final String PROVINCE_CURRENT = "PROVINCE_CURRENT";
    public static final String GRID_CURRENT = "GRID_CURRENT";
    /** Dự báo theo giờ của 34 tỉnh -> hourly_forecasts. */
    public static final String PROVINCE_HOURLY_FORECAST = "PROVINCE_HOURLY_FORECAST";

    private WeatherJobs() {
    }
}
