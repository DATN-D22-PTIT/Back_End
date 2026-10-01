package com.weather.service1.model;

import java.time.Instant;

/**
 * Thời tiết tại một vùng / điểm lưới và thời điểm quan trắc (không phải @Document). Cũng là giá trị JSON của khóa mã vùng
 * ("01", "20333"...) trên Hazelcast weather-current theo quy ước của hazelcast-service.
 */
public record WeatherSnapshotEntry(Instant observedAt, WeatherMetrics metrics) {
}
