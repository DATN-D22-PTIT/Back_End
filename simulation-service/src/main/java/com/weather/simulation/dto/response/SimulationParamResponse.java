package com.weather.simulation.dto.response;

/** Một tham số mô phỏng: kind DELTA (cộng thêm theo unit) | PERCENT (đổi theo % giá trị gốc). */
public record SimulationParamResponse(String key, String unit, String kind, double min, double max, double step,
                                      double defaultValue) {
}
