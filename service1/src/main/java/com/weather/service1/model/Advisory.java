package com.weather.service1.model;

import java.time.Instant;

/**
 * Một cảnh báo đã đánh giá của một vùng (không phải @Document): khoảng [from, to) và giá trị đỉnh peakValue (đơn vị unit):
 * nhiệt độ cao nhất / trung bình ngày thấp nhất (°C), lượng mưa 24 giờ lớn nhất (mm), gió giật lớn nhất (km/h), độ ẩm lớn
 * nhất (%), tầm nhìn nhỏ nhất (m). Cũng là phần tử JSON của ảnh chụp {@link AdvisorySnapshot} trên Hazelcast.
 */
public record Advisory(AdvisoryType type, AdvisoryLevel level, Instant from, Instant to, double peakValue, String unit) {
}
