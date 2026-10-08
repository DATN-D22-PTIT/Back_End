package com.weather.service1.dto.response;

/**
 * Ngưỡng lưu lượng ngày của một trạm (m³/s): phân vị 50 / 90 / 98 của 3 năm gần nhất (null khi chưa tính). Mức HIGH / VERY_HIGH
 * là mức tương đối theo khí hậu của trạm, không phải báo động chính thức BĐ1-BĐ3.
 */
public record FloodThresholdsResponse(Double p50, Double p90, Double p98) {
}
