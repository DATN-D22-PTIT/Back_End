package com.weather.simulation.client.dto;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Trạng thái ai-engine (GET /health): reachable = gọi được và trả lời hợp lệ; loadedModels = các model đã nạp (id = _id hex của
 * ai_model_versions). checkedAt = thời điểm kiểm tra.
 */
public record EngineHealth(boolean reachable, String status, String version, List<LoadedModel> loadedModels,
                           Instant checkedAt) {

    public static EngineHealth unreachable(Instant checkedAt) {
        return new EngineHealth(false, null, null, List.of(), checkedAt);
    }

    /** true nếu model {@code modelId} đang được nạp. */
    public boolean isLoaded(String modelId) {
        return modelId != null && loadedModels != null
                && loadedModels.stream().anyMatch(m -> Objects.equals(modelId, m.id()));
    }

    /** Một model đã nạp trong engine. */
    public record LoadedModel(String id, String name, String version, String purpose) {
    }
}
