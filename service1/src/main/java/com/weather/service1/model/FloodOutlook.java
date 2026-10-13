package com.weather.service1.model;

import java.util.List;

/**
 * Lưu lượng theo ngày của một trạm kèm ngưỡng của trạm (không phải @Document): đầu vào của luật cảnh báo lũ
 * ({@code AdvisoryRules#floods}), dựng từ river_stations + river_discharge.
 */
public record FloodOutlook(String stationId, String provinceCode, RiverStation.Thresholds thresholds,
                           List<RiverDischarge.Day> days) {
}
