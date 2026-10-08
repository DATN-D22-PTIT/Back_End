package com.weather.service1.dto.response;

import java.util.List;

/**
 * Các mốc giờ có dự báo lưới cho thanh thời gian (GET /api/v1/map/weather/times), ISO-8601 +07:00: issuedAt = lượt phát hành
 * mới nhất (null khi chưa có), current = giờ hiện tại, times = từ giờ hiện tại tới giờ dự báo xa nhất (tối đa
 * app.weather.timeline-hours mốc, bước 1 giờ; rỗng khi chưa có dự báo).
 */
public record WeatherTimesResponse(String issuedAt, String current, List<String> times) {
}
