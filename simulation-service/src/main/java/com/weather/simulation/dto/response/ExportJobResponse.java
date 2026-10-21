package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.List;

/**
 * Yêu cầu xuất dữ liệu (UC5.3). dataset có ở cả cấp ngoài và trong filterCriteria. Tải file bằng
 * GET /data/exports/{id}/download khi status = COMPLETED.
 */
public record ExportJobResponse(String id, String dataset, String status, String format, FilterCriteria filterCriteria,
                                String requestedBy, String requestedByName, String fileName, Long fileSize,
                                Long rowCount, Boolean truncated, String errorCode, String errorMessage,
                                Instant createdAt, Instant startedAt, Instant finishedAt, Instant expiresAt) {

    public record FilterCriteria(String dataset, List<String> regionCodes, Instant from, Instant to, List<String> metrics,
                                 String sessionId) {
    }
}
