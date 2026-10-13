package com.weather.service2.model;

/**
 * Nguy cơ dông theo giờ (heuristic từ CAPE, lifted index, xác suất mưa, mã thời tiết; ngưỡng app.forecast.thunder.*).
 * Thứ tự khai báo = mức tăng dần. Lưu / trả dạng tên enum.
 */
public enum ThunderRisk {
    NONE, LOW, MODERATE, HIGH, VERY_HIGH;

    /** Nâng {@code levels} mức, tối đa VERY_HIGH. */
    public ThunderRisk raise(int levels) {
        ThunderRisk[] all = values();
        return all[Math.min(all.length - 1, Math.max(0, ordinal() + levels))];
    }

    /** Mức cao hơn của hai mức (null = thiếu số liệu, bị bỏ qua). */
    public static ThunderRisk max(ThunderRisk a, ThunderRisk b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.ordinal() >= b.ordinal() ? a : b;
    }

    /** Mức thấp hơn của hai mức (cả hai khác null). */
    public static ThunderRisk min(ThunderRisk a, ThunderRisk b) {
        return a.ordinal() <= b.ordinal() ? a : b;
    }
}
