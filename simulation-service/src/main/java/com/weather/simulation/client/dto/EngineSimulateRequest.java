package com.weather.simulation.client.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Body POST /v1/simulate của ai-engine (hợp đồng 2.3): baseline theo giờ của từng tỉnh (tâm tỉnh lat/lon, diện tích
 * areaKm2 - engine dùng làm bán kính vùng điều chỉnh) và điều chỉnh chung (global, đủ sáu khóa tham số) + riêng từng nhóm
 * tỉnh (areas, ghi đè global cho các tỉnh đó). mode: SHOCK | SUSTAINED (cách áp điều chỉnh).
 */
public record EngineSimulateRequest(String sessionId, String modelVersionId, Instant start, int hours, int stepHours,
                                    List<Region> regions, Adjustments adjustments, String mode, Event event) {

    /** Mô phỏng một đợt thời tiết có thật (null = kịch bản tự đặt thông số, dùng adjustments / mode). */
    public record Event(String id, double strength) {
    }

    public record Region(String regionCode, Double lat, Double lon, Double areaKm2, List<EngineHourValues> baseline) {
    }

    public record Adjustments(Map<String, Double> global, List<Area> areas) {
    }

    public record Area(List<String> regionCodes, Map<String, Double> params) {
    }
}
