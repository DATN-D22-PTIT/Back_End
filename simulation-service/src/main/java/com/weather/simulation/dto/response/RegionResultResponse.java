package com.weather.simulation.dto.response;

/**
 * Kết quả một tỉnh tại một giờ (GET /sessions/{id}/results?time=): baseline đã dùng khi chạy và giá trị dự đoán; replay = model
 * tái hiện đợt thời tiết (null nếu phiên không theo đợt thời tiết).
 */
public record RegionResultResponse(String regionCode, String regionName, MetricsResponse baseline,
                                   MetricsResponse predicted, String baselineSource, MetricsResponse replay) {
}
