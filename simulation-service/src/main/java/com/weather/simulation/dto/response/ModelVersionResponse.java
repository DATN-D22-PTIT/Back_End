package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.Map;

/** Phiên bản model AI (UC5.4); loaded = đang được ai-engine nạp (false nếu engine không chạy). */
public record ModelVersionResponse(String id, String name, String version, String purpose, String status,
                                   String framework, String artifactPath, Map<String, Object> metrics, String changelog,
                                   Map<String, Object> trainingInfo, Instant deployedAt, String createdBy,
                                   Instant createdAt, Instant updatedAt, boolean loaded) {
}
