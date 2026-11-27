package com.weather.simulation.constant;

import java.util.List;

/**
 * Sáu chỉ số dùng trong mô phỏng / đánh giá / tra cứu (cùng tên trường metrics của service2): nhiệt độ °C, độ ẩm %,
 * lượng mưa mm/h, gió m/s (không đổi đơn vị ở BE), áp suất mực biển hPa, mây %.
 */
public final class MetricKeys {

    public static final String TEMP = "temp";
    public static final String HUMIDITY = "humidity";
    public static final String PRECIPITATION = "precipitation";
    public static final String WIND_SPEED = "windSpeed";
    public static final String WIND_DIRECTION = "windDirection";
    public static final String PRESSURE = "pressure";
    public static final String CLOUD_COVER = "cloudCover";

    /** Thứ tự cố định (cột Excel, danh sách đánh giá). */
    public static final List<String> ALL = List.of(TEMP, HUMIDITY, PRECIPITATION, WIND_SPEED, PRESSURE, CLOUD_COVER);

    private MetricKeys() {
    }
}
