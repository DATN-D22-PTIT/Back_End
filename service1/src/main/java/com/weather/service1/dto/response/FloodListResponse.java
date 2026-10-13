package com.weather.service1.dto.response;

import com.weather.service1.model.FloodLevel;

import java.util.List;

/**
 * Lưu lượng sông của các trạm (GET /api/v1/map/floods): generatedAt = lượt lấy dữ liệu mới nhất (ISO +07:00), source =
 * "Open-Meteo (GloFAS)". Lưu lượng m³/s; level NORMAL | HIGH (&ge; P90) | VERY_HIGH (&ge; P98), null khi thiếu số liệu / ngưỡng.
 */
public record FloodListResponse(String generatedAt, String source, List<Station> stations) {

    /** Một trạm: today = hôm nay, peak = ngày lưu lượng lớn nhất trong app.flood.outlook-days ngày từ hôm nay. */
    public record Station(String id, String name, String river, String provinceCode, double lat, double lon, Today today,
                          FloodLevel level, Peak peak, FloodThresholdsResponse thresholds) {
    }

    /** Lưu lượng hôm nay (date yyyy-MM-dd). */
    public record Today(String date, Double discharge) {
    }

    /** Đỉnh lưu lượng dự báo. */
    public record Peak(String date, Double discharge, FloodLevel level) {
    }
}
