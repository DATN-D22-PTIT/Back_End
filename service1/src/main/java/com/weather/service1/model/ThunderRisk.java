package com.weather.service1.model;

/**
 * Mức nguy cơ dông của một giờ do service2 tính (trường thunderRisk của GET /api/v1/forecast/hourly: heuristic CAPE, chỉ số
 * nâng LI, xác suất mưa, mã thời tiết 95/96/99), theo thứ tự tăng dần.
 */
public enum ThunderRisk {
    NONE,
    LOW,
    MODERATE,
    HIGH,
    VERY_HIGH;

    /** Mã của service2 -> mức; null / mã lạ -> null (thiếu số liệu). */
    public static ThunderRisk parse(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        try {
            return valueOf(code.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public boolean atLeast(ThunderRisk other) {
        return other != null && compareTo(other) >= 0;
    }
}
