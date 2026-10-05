package com.weather.service2.util;

/** Tính toán địa lý đơn giản (haversine, kiểm tra toạ độ). */
public final class GeoMathUtils {

    private static final double EARTH_RADIUS_KM = 6371.0088;

    private GeoMathUtils() {
    }

    /** Khoảng cách haversine (km). */
    public static double distanceKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_KM * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    public static double round(double value, int decimals) {
        double f = Math.pow(10, decimals);
        return Math.round(value * f) / f;
    }

    public static boolean validLat(Double lat) {
        return lat != null && !lat.isNaN() && lat >= -90 && lat <= 90;
    }

    public static boolean validLon(Double lon) {
        return lon != null && !lon.isNaN() && lon >= -180 && lon <= 180;
    }
}
