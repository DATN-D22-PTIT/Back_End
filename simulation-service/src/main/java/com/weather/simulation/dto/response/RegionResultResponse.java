package com.weather.simulation.dto.response;

/** Kết quả một tỉnh tại một giờ (GET /sessions/{id}/results?time=): baseline đã dùng khi chạy và giá trị dự đoán. */
public record RegionResultResponse(String regionCode, String regionName, MetricsResponse baseline,
                                   MetricsResponse predicted, String baselineSource) {
}
