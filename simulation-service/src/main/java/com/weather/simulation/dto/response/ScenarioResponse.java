package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Kịch bản mô phỏng: area cùng hình dạng với request (thêm affectedRegionCodes của vùng tự vẽ), regionCodes = các tỉnh
 * kịch bản bao phủ, period có end = start + hours.
 */
public record ScenarioResponse(String id, String name, String description, Area area, Period period,
                               Map<String, Double> adjustedParams, String mode, List<String> regionCodes, String status,
                               EventForcingResponse event,
                               String createdBy, Instant createdAt, Instant updatedAt) {

    public record Area(String type, String regionCode, String zoneCode, List<CustomArea> customAreas) {
    }

    public record CustomArea(String name, Map<String, Object> polygon, List<String> affectedRegionCodes,
                             Map<String, Double> adjustedParams) {
    }

    public record Period(Instant start, Instant end, Integer hours) {
    }
}
