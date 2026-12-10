package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Phiên mô phỏng (UC3.4). errorMessage đã dịch theo Accept-Language (kèm chi tiết kỹ thuật); hasEvaluation = đã có kết quả
 * đánh giá. periodStart / periodEnd / regionCodes / adjustedParams / mode là ảnh chụp kịch bản lúc chạy.
 */
public record SessionResponse(String id, String scenarioId, String scenarioName, String modelVersionId, String modelName,
                              String modelVersion, String status, Integer progress, Integer forecastHours, String note,
                              Instant createdAt, Instant startedAt, Instant finishedAt, String errorCode,
                              String errorMessage, boolean hasEvaluation, String runBy, Instant periodStart,
                              Instant periodEnd, List<String> regionCodes, Map<String, Double> adjustedParams,
                              String mode, EventForcingResponse event) {
}
