package com.weather.simulation.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Kiểm tra / chuẩn hóa GeoJSON Polygon do người dùng vẽ (vùng CUSTOM của kịch bản). */
public final class GeoJsonUtils {

    private static final String TYPE_POLYGON = "Polygon";
    /** Vòng khép kín tối thiểu: 3 đỉnh + điểm lặp lại đỉnh đầu. */
    private static final int MIN_RING_POSITIONS = 4;
    /** Giới hạn số đỉnh của một vòng (tránh document quá lớn). */
    private static final int MAX_RING_POSITIONS = 5_000;

    private GeoJsonUtils() {
    }

    /**
     * Chuẩn hóa Polygon: {type: "Polygon", coordinates: [[[lon, lat], ...], ...]} với tọa độ số trong khoảng hợp lệ; vòng
     * chưa khép thì tự thêm điểm đầu vào cuối.
     *
     * @throws IllegalArgumentException nếu không phải Polygon hợp lệ
     */
    public static Map<String, Object> normalizePolygon(Map<String, Object> geometry) {
        if (geometry == null || !TYPE_POLYGON.equals(geometry.get("type"))) {
            throw new IllegalArgumentException("type phải là Polygon");
        }
        if (!(geometry.get("coordinates") instanceof List<?> rings) || rings.isEmpty()) {
            throw new IllegalArgumentException("coordinates rỗng");
        }
        List<List<List<Double>>> outRings = new ArrayList<>();
        for (Object ringObj : rings) {
            if (!(ringObj instanceof List<?> ring)) {
                throw new IllegalArgumentException("vòng không hợp lệ");
            }
            List<List<Double>> positions = new ArrayList<>();
            for (Object posObj : ring) {
                positions.add(position(posObj));
            }
            if (!positions.isEmpty() && !positions.get(0).equals(positions.get(positions.size() - 1))) {
                positions.add(positions.get(0));
            }
            if (positions.size() < MIN_RING_POSITIONS || positions.size() > MAX_RING_POSITIONS) {
                throw new IllegalArgumentException("số đỉnh không hợp lệ");
            }
            outRings.add(positions);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("type", TYPE_POLYGON);
        out.put("coordinates", outRings);
        return out;
    }

    private static List<Double> position(Object posObj) {
        if (!(posObj instanceof List<?> pos) || pos.size() < 2) {
            throw new IllegalArgumentException("tọa độ không hợp lệ");
        }
        if (!(pos.get(0) instanceof Number lonNum) || !(pos.get(1) instanceof Number latNum)) {
            throw new IllegalArgumentException("tọa độ không phải số");
        }
        double lon = lonNum.doubleValue();
        double lat = latNum.doubleValue();
        if (Double.isNaN(lon) || Double.isNaN(lat) || lon < -180 || lon > 180 || lat < -90 || lat > 90) {
            throw new IllegalArgumentException("tọa độ ngoài khoảng");
        }
        return List.of(lon, lat);
    }
}
