package com.weather.service1.util;

import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.util.AffineTransformation;

/**
 * Tính toán địa lý đơn giản.
 */
public final class GeoMathUtils {

    private static final double EARTH_RADIUS_KM = 6371.0088;
    /** Độ dài một độ vĩ (m) trên cầu bán kính trung bình. */
    private static final double METERS_PER_DEGREE = EARTH_RADIUS_KM * 1000 * Math.PI / 180;

    private GeoMathUtils() {
    }

    /**
     * Khoảng cách (m) từ điểm (lon, lat) tới hình học WGS84 (0 nếu điểm nằm trong / trên hình học): chiếu phương vị đều
     * (equirectangular) quanh điểm, kinh độ nhân cos(lat). Sai số dưới 0,5 % với khoảng cách vài chục km ở vĩ độ Việt Nam.
     */
    public static double distanceMeters(Geometry geometry, double lon, double lat) {
        double k = Math.cos(Math.toRadians(lat));
        Geometry scaled = AffineTransformation.scaleInstance(k, 1, lon, lat).transform(geometry);
        return scaled.distance(GeoJsonUtils.point(lon, lat)) * METERS_PER_DEGREE;
    }

    /**
     * Cận dưới (m) của khoảng cách từ điểm tới hộp bao [minLon, minLat, maxLon, maxLat] theo cùng phép chiếu với
     * {@link #distanceMeters}: dùng để bỏ qua nhanh hình học ở xa.
     */
    public static double envelopeDistanceMeters(double minLon, double minLat, double maxLon, double maxLat, double lon, double lat) {
        double dx = Math.max(0, Math.max(minLon - lon, lon - maxLon)) * Math.cos(Math.toRadians(lat));
        double dy = Math.max(0, Math.max(minLat - lat, lat - maxLat));
        return Math.hypot(dx, dy) * METERS_PER_DEGREE;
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
