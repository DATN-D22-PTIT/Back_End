package com.weather.simulation.dto.response;

import java.time.Instant;
import java.util.List;

/** Trạng thái ai-engine (GET /data/models/engine). */
public record EngineStatusResponse(boolean reachable, String version, List<LoadedModel> loadedModels, Instant checkedAt) {

    public record LoadedModel(String id, String name, String version, String purpose) {
    }
}
