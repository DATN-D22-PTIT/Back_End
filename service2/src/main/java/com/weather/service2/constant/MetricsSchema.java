package com.weather.service2.constant;

/**
 * Phiên bản bộ chỉ số (metrics) service2 ghi vào hourly_forecasts / daily_forecasts / observed_weather_history
 * (trường {@code metricsVersion} của document). Bản ghi thiếu trường này là phiên bản 1.
 * <ul>
 *     <li>1: 15 chỉ số, {@code pressure} = áp suất mặt đất (surface_pressure), {@code rain} trùng {@code precipitation}.</li>
 *     <li>2: bộ chỉ số đầy đủ (41 biến giờ Open-Meteo + chỉ số tính thêm), {@code pressure} = áp suất mực biển
 *     (pressure_msl), {@code rain} lấy từ biến {@code rain}.</li>
 * </ul>
 * Tăng số khi đổi nghĩa / đơn vị một trường đã có: dự báo của phiên bản cũ bị coi là cũ (nạp lại ngay), đối chiếu hôm qua
 * không so áp suất giữa hai phiên bản khác nhau.
 */
public final class MetricsSchema {

    public static final int CURRENT_VERSION = 2;

    private MetricsSchema() {
    }

    /** true nếu {@code version} (null = phiên bản 1) là phiên bản hiện hành. */
    public static boolean isCurrent(Integer version) {
        return version != null && version >= CURRENT_VERSION;
    }
}
