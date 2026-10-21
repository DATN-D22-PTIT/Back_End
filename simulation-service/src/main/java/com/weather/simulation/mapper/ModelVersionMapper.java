package com.weather.simulation.mapper;

import com.weather.simulation.client.dto.EngineHealth;
import com.weather.simulation.dto.response.AvailabilityResponse;
import com.weather.simulation.dto.response.EngineStatusResponse;
import com.weather.simulation.dto.response.ModelVersionResponse;
import com.weather.simulation.model.AiModelVersion;
import org.springframework.stereotype.Component;

import java.util.List;

/** Model AI / trạng thái ai-engine -> DTO. */
@Component
public class ModelVersionMapper {

    public ModelVersionResponse toResponse(AiModelVersion m, boolean loaded) {
        return new ModelVersionResponse(m.getId(), m.getName(), m.getVersion(), m.getPurpose(), m.getStatus(),
                m.getFramework(), m.getArtifactPath(), m.getMetrics(), m.getChangelog(), m.getTrainingInfo(),
                m.getDeployedAt(), m.getCreatedBy(), m.getCreatedAt(), m.getUpdatedAt(), loaded);
    }

    public AvailabilityResponse.ModelRef toRef(AiModelVersion m) {
        return m == null ? null : new AvailabilityResponse.ModelRef(m.getId(), m.getName(), m.getVersion());
    }

    public EngineStatusResponse toEngineStatus(EngineHealth h) {
        List<EngineStatusResponse.LoadedModel> models = h.loadedModels() == null ? List.of() : h.loadedModels().stream()
                .map(m -> new EngineStatusResponse.LoadedModel(m.id(), m.name(), m.version(), m.purpose()))
                .toList();
        return new EngineStatusResponse(h.reachable(), h.version(), models, h.checkedAt());
    }
}
