package com.weather.service2.util;

import java.util.List;

/** Trung bình hướng gió theo vector (không dùng trung bình số học của độ để tránh lỗi 350° và 10°). */
public final class WindVector {

    private WindVector() {
    }

    /**
     * Hướng gió đại diện (0-360, hướng gió thổi TỚI theo quy ước Open-Meteo wind_direction_10m là hướng FROM,
     * nhưng trung bình vector không đổi bản chất). Trả null nếu danh sách rỗng.
     */
    public static Double averageDirection(List<Double> directions) {
        if (directions == null || directions.isEmpty()) {
            return null;
        }
        double sumSin = 0;
        double sumCos = 0;
        int n = 0;
        for (Double d : directions) {
            if (d == null) {
                continue;
            }
            double rad = Math.toRadians(d);
            sumSin += Math.sin(rad);
            sumCos += Math.cos(rad);
            n++;
        }
        if (n == 0) {
            return null;
        }
        double deg = Math.toDegrees(Math.atan2(sumSin, sumCos));
        return (deg % 360 + 360) % 360;
    }
}
