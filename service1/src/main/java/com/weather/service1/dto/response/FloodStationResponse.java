package com.weather.service1.dto.response;

import com.weather.service1.model.FloodLevel;

import java.util.List;

/**
 * Lưu lượng theo ngày của một trạm (GET /api/v1/map/floods/{id}?days=): app.flood.past-days ngày qua + {@code days} ngày từ hôm
 * nay; generatedAt (ISO +07:00) / source kèm theo để ghi công. Lưu lượng m³/s.
 */
public record FloodStationResponse(Station station, String generatedAt, String source, List<Day> daily) {

    /** Thông tin trạm; level = mức hôm nay. */
    public record Station(String id, String name, String river, String provinceCode, double lat, double lon, FloodLevel level,
                          FloodThresholdsResponse thresholds) {
    }

    /** Một ngày (yyyy-MM-dd): dischargeMax / dischargeMin của dự báo tổ hợp; forecast = ngày từ hôm nay trở đi. */
    public record Day(String date, Double discharge, Double dischargeMax, Double dischargeMin, boolean forecast) {
    }
}
