package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.client.AiEngineClient;
import com.weather.simulation.client.dto.EngineHealth;
import com.weather.simulation.constant.DataConstants;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.dto.request.ModelRequest;
import com.weather.simulation.dto.response.EngineStatusResponse;
import com.weather.simulation.dto.response.ModelVersionResponse;
import com.weather.simulation.exception.AiEngineException;
import com.weather.simulation.mapper.ModelVersionMapper;
import com.weather.simulation.model.AiModelVersion;
import com.weather.simulation.repository.AiModelVersionRepository;
import com.weather.simulation.repository.SimulationSessionRepository;
import com.weather.simulation.service.EngineStatusService;
import com.weather.simulation.service.ModelVersionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class ModelVersionServiceImpl implements ModelVersionService {

    private final AiModelVersionRepository modelRepository;
    private final SimulationSessionRepository sessionRepository;
    private final EngineStatusService engineStatus;
    private final AiEngineClient engine;
    private final ModelVersionMapper mapper;

    @Override
    public List<ModelVersionResponse> list(String purpose, String status) {
        EngineHealth health = engineStatus.current();
        return modelRepository.search(upper(purpose), upper(status)).stream()
                .map(m -> mapper.toResponse(m, health.isLoaded(m.getId())))
                .toList();
    }

    @Override
    public ModelVersionResponse get(String id) {
        return toResponse(load(id));
    }

    @Override
    public ModelVersionResponse create(JwtUserPrincipal user, ModelRequest request) {
        String name = request.name().trim();
        String version = request.version().trim();
        if (modelRepository.existsByNameAndVersion(name, version)) {
            throw AppException.conflict(MessageKeys.MODEL_DUPLICATE);
        }
        Instant now = Instant.now();
        AiModelVersion model = AiModelVersion.builder()
                .name(name)
                .version(version)
                .purpose(request.purpose())
                .status(DataConstants.MODEL_DRAFT)
                .framework(blank(request.framework()))
                .artifactPath(request.artifactPath().trim())
                .metrics(request.metrics())
                .changelog(blank(request.changelog()))
                .trainingInfo(request.trainingInfo())
                .deployedAt(null)
                .createdBy(user.userId())
                .createdAt(now)
                .updatedAt(now)
                .build();
        try {
            return toResponse(modelRepository.insert(model));
        } catch (DuplicateKeyException e) {
            throw AppException.conflict(MessageKeys.MODEL_DUPLICATE);
        }
    }

    @Override
    public ModelVersionResponse update(String id, ModelRequest request) {
        AiModelVersion model = load(id);
        String name = request.name().trim();
        String version = request.version().trim();
        String artifactPath = request.artifactPath().trim();
        if (DataConstants.MODEL_DEPLOYED.equals(model.getStatus())
                && (!Objects.equals(artifactPath, model.getArtifactPath())
                || !Objects.equals(request.purpose(), model.getPurpose()))) {
            throw AppException.conflict(MessageKeys.MODEL_ARTIFACT_LOCKED);
        }
        modelRepository.findByNameAndVersion(name, version)
                .filter(other -> !other.getId().equals(model.getId()))
                .ifPresent(other -> {
                    throw AppException.conflict(MessageKeys.MODEL_DUPLICATE);
                });
        model.setName(name);
        model.setVersion(version);
        model.setPurpose(request.purpose());
        model.setFramework(blank(request.framework()));
        model.setArtifactPath(artifactPath);
        model.setMetrics(request.metrics());
        model.setChangelog(blank(request.changelog()));
        model.setTrainingInfo(request.trainingInfo());
        model.setUpdatedAt(Instant.now());
        try {
            return toResponse(modelRepository.save(model));
        } catch (DuplicateKeyException e) {
            throw AppException.conflict(MessageKeys.MODEL_DUPLICATE);
        }
    }

    @Override
    public ModelVersionResponse updateStatus(String id, String status) {
        AiModelVersion model = load(id);
        Instant now = Instant.now();
        if (DataConstants.MODEL_DEPLOYED.equals(status)) {
            if (model.getArtifactPath() == null || model.getArtifactPath().isBlank()) {
                throw AppException.badRequest(MessageKeys.MODEL_ARTIFACT_REQUIRED);
            }
            model.setDeployedAt(now);
        }
        model.setStatus(status);
        model.setUpdatedAt(now);
        modelRepository.save(model);
        if (DataConstants.MODEL_DEPLOYED.equals(status)) {
            long retired = modelRepository.retireDeployed(model.getPurpose(), model.getId(), now);
            if (retired > 0) {
                log.info("Triển khai model {} ({}): {} bản DEPLOYED trước chuyển RETIRED", model.getId(), model.getPurpose(),
                        retired);
            }
        }
        reloadEngine();
        return toResponse(load(id));
    }

    @Override
    public void delete(String id) {
        AiModelVersion model = load(id);
        if (!DataConstants.MODEL_DELETABLE_STATUSES.contains(model.getStatus())) {
            throw AppException.conflict(MessageKeys.MODEL_DELETE_STATUS);
        }
        if (sessionRepository.existsByModelVersionId(model.getId())) {
            throw AppException.conflict(MessageKeys.MODEL_IN_USE);
        }
        modelRepository.deleteById(model.getId());
    }

    @Override
    public EngineStatusResponse engineStatus() {
        return mapper.toEngineStatus(engineStatus.current());
    }

    /** Yêu cầu ai-engine nạp lại model DEPLOYED (không bắt buộc thành công: engine tự nạp lại theo chu kỳ / khi khởi động). */
    private void reloadEngine() {
        try {
            engine.reloadModels();
        } catch (AiEngineException e) {
            log.info("Không yêu cầu được ai-engine nạp lại model: {}", e.getMessage());
        } finally {
            engineStatus.invalidate();
        }
    }

    private AiModelVersion load(String id) {
        return modelRepository.findById(id).orElseThrow(() -> AppException.notFound(MessageKeys.MODEL_NOT_FOUND));
    }

    private ModelVersionResponse toResponse(AiModelVersion m) {
        return mapper.toResponse(m, engineStatus.current().isLoaded(m.getId()));
    }

    private static String blank(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String upper(String s) {
        return s == null || s.isBlank() ? null : s.trim().toUpperCase();
    }
}
