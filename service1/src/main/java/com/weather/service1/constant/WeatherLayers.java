package com.weather.service1.constant;

/** Khóa các lớp thời tiết mặc định trên bản đồ (_id của weather_layer_configs). */
public final class WeatherLayers {

    public static final String TEMP = "temp";
    public static final String CLOUD = "cloud";
    /** Lớp gió: giá trị kèm hướng gió và thành phần u / v. */
    public static final String WIND = "wind";
    /** Lớp mưa: giá trị kèm xác suất mưa. */
    public static final String RAIN = "rain";

    private WeatherLayers() {
    }
}
