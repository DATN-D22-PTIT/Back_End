package com.weather.service1.dto.response;

import com.weather.service1.model.StormCategory;

import java.util.List;
import java.util.Map;

/**
 * Một cơn bão / áp thấp nhiệt đới (phần tử của GET /api/v1/map/storms, toàn bộ GET /api/v1/map/storms/{id}). Thời gian ISO
 * +07:00, gió km/h (gió duy trì), khoảng cách km. alertLevel GREEN | ORANGE | RED (GDACS); category theo gió duy trì lớn nhất đã
 * đạt (thang Việt Nam); affectsVietnam / nearestDistanceKm theo vị trí hiện tại + dự báo; cone = nón dự báo (GeoJSON geometry)
 * hoặc null.
 */
public record StormResponse(String id, String name, String alertLevel, boolean active, StormCategory category, Double maxWindKmh,
                            boolean affectsVietnam, Double nearestDistanceKm, String startedAt, String updatedAt,
                            Position position, List<TrackPoint> track, Map<String, Object> cone) {

    /** Vị trí hiện tại. */
    public record Position(String time, double lat, double lon, Double windKmh, StormCategory category) {
    }

    /** Một điểm đường đi; forecast = true là điểm dự báo. */
    public record TrackPoint(String time, double lat, double lon, Double windKmh, StormCategory category, boolean forecast) {
    }
}
