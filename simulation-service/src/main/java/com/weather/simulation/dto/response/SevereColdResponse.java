package com.weather.simulation.dto.response;

import java.time.LocalDate;
import java.util.List;

/**
 * Rét hại theo ngày của một phiên: nhiệt độ trung bình ngày dưới thresholdCelsius. Chỉ gồm các ngày (giờ Việt Nam) có đủ 24 giờ
 * kết quả; regions = các tỉnh rét hại ở số liệu nền hoặc ở kịch bản.
 */
public record SevereColdResponse(double thresholdCelsius, List<Day> days) {

    /** baselineCount / predictedCount: số tỉnh rét hại ở số liệu nền / ở kịch bản. */
    public record Day(LocalDate date, int baselineCount, int predictedCount, List<Region> regions) {
    }

    /** Nhiệt độ trung bình ngày (°C) ở số liệu nền và ở kịch bản. */
    public record Region(String regionCode, String regionName, double baselineMean, double predictedMean,
                         boolean baselineSevere, boolean predictedSevere) {
    }
}
