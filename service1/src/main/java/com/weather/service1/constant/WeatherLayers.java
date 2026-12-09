package com.weather.service1.constant;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Khóa các lớp thời tiết mặc định trên bản đồ (_id của weather_layer_configs). */
public final class WeatherLayers {

    public static final String TEMP = "temp";
    public static final String CLOUD = "cloud";
    /** Lớp gió: giá trị kèm hướng gió và thành phần u / v. */
    public static final String WIND = "wind";
    /** Lớp mưa: giá trị kèm xác suất mưa. */
    public static final String RAIN = "rain";
    public static final String HUMIDITY = "humidity";
    public static final String PRESSURE = "pressure";
    public static final String VISIBILITY = "visibility";
    public static final String UV = "uv";
    public static final String DEW_POINT = "dewPoint";
    /** Lớp gió giật: giá trị kèm hướng gió. */
    public static final String GUSTS = "gusts";
    /** Lớp CAPE (J/kg, năng lượng đối lưu khả dụng). */
    public static final String THUNDER = "thunder";
    public static final String FEELS_LIKE = "feelsLike";

    /**
     * Lớp hiển thị số liệu job tỉnh 15 phút (region_weather_current) khi không truyền time; lớp khác (và mọi lớp khi có time)
     * lấy dự báo theo giờ của điểm tỉnh / điểm lưới (weather_grid_forecast).
     */
    public static final Set<String> REALTIME = Set.of(TEMP, CLOUD, WIND, RAIN);

    /**
     * Chỉ số đi kèm giá trị của từng lớp (trường {@code extra} của GET /map/weather, hiện ở chú thích khi rê chuột lên tỉnh /
     * xã): tên trường của WeatherMetrics. Lớp không có trong bảng -> không kèm.
     */
    public static final Map<String, List<String>> EXTRAS = Map.of(
            TEMP, List.of("feelsLike", "humidity"),
            FEELS_LIKE, List.of("temp", "humidity"),
            WIND, List.of("windGusts"),
            GUSTS, List.of("windSpeed"),
            HUMIDITY, List.of("temp", "dewPoint"),
            DEW_POINT, List.of("temp", "humidity"),
            CLOUD, List.of("precipitationProbability"),
            UV, List.of("cloudCover"));

    private WeatherLayers() {
    }
}
