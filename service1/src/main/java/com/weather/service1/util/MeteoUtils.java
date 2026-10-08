package com.weather.service1.util;

/** Công thức khí tượng dùng chung (hàm tĩnh). */
public final class MeteoUtils {

    /** Hệ số Magnus theo Sonntag (1990), WMO-No. 8 phụ lục 4.B: e_s(t) = 6,112·exp(17,62·t / (243,12 + t)) hPa, trên mặt nước, -45..60 °C. */
    static final double MAGNUS_B = 17.62;
    static final double MAGNUS_C = 243.12;

    private MeteoUtils() {
    }

    /**
     * Điểm sương (°C, làm tròn 0,1) từ nhiệt độ {@code tempC} (°C) và độ ẩm tương đối {@code humidity} (%) theo công thức Magnus:
     * γ = ln(RH/100) + b·t/(c + t), Td = c·γ/(b − γ). Thiếu dữ liệu hoặc độ ẩm &le; 0 -> null; độ ẩm &gt; 100 tính như 100.
     */
    public static Double dewPoint(Double tempC, Double humidity) {
        if (tempC == null || humidity == null || humidity <= 0) {
            return null;
        }
        double rh = Math.min(100.0, humidity);
        double gamma = Math.log(rh / 100.0) + MAGNUS_B * tempC / (MAGNUS_C + tempC);
        return round1(MAGNUS_C * gamma / (MAGNUS_B - gamma));
    }

    public static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
