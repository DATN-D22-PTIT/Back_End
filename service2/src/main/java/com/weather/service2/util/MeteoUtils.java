package com.weather.service2.util;

/** Công thức khí tượng tính thêm từ số liệu Open-Meteo (không gọi API). Thiếu số liệu -> null. */
public final class MeteoUtils {

    /**
     * Hệ số độ cao chân mây đối lưu theo chênh lệch nhiệt độ - điểm sương (xấp xỉ Espy: khoảng 125 m cho mỗi °C, do không khí
     * khô giảm nhiệt nhanh hơn điểm sương khi bốc lên).
     */
    public static final double CLOUD_BASE_METERS_PER_DEGREE = 125.0;

    private MeteoUtils() {
    }

    /** Độ cao chân mây (m) = 125 × (nhiệt độ − điểm sương), không âm; null nếu thiếu một trong hai. */
    public static Double cloudBase(Double temp, Double dewPoint) {
        if (temp == null || dewPoint == null) {
            return null;
        }
        return round(Math.max(0, CLOUD_BASE_METERS_PER_DEGREE * (temp - dewPoint)), 0);
    }

    /** Làm tròn {@code decimals} chữ số thập phân; null giữ null. */
    public static Double round(Double value, int decimals) {
        if (value == null) {
            return null;
        }
        double f = Math.pow(10, decimals);
        return Math.round(value * f) / f;
    }
}
