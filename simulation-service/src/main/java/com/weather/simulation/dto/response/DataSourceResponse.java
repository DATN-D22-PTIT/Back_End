package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.Map;

/**
 * Nguồn dữ liệu (UC5.5): syncSupported = có job đồng bộ ở service1 / service2 (POST /sources/{code}/sync được);
 * lastIngestion = lượt thu thập gần nhất (null nếu chưa có).
 */
public record DataSourceResponse(String code, String name, String type, String connectionMethod, String endpointUrl,
                                 String coverageArea, Map<String, Object> config, String status, Instant lastSyncAt,
                                 boolean syncSupported, LastIngestion lastIngestion, Instant createdAt,
                                 Instant updatedAt) {

    public record LastIngestion(Instant collectedAt, String status) {
    }
}
