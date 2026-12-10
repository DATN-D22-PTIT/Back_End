package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.client.dto.EngineHealth;
import com.weather.simulation.constant.DataConstants;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.dto.request.RunRequest;
import com.weather.simulation.dto.response.AvailabilityResponse;
import com.weather.simulation.dto.response.SessionResponse;
import com.weather.simulation.mapper.ModelVersionMapper;
import com.weather.simulation.mapper.ScenarioMapper;
import com.weather.simulation.mapper.SessionMapper;
import com.weather.simulation.model.AiModelVersion;
import com.weather.simulation.model.SimulationScenario;
import com.weather.simulation.model.SimulationSession;
import com.weather.simulation.repository.AiModelVersionRepository;
import com.weather.simulation.repository.SimulationScenarioRepository;
import com.weather.simulation.repository.SimulationSessionRepository;
import com.weather.simulation.service.EngineStatusService;
import com.weather.simulation.service.SimulationExecutionService;
import com.weather.simulation.service.SimulationRunService;
import com.weather.simulation.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class SimulationRunServiceImpl implements SimulationRunService {

    private final AiModelVersionRepository modelRepository;
    private final SimulationScenarioRepository scenarioRepository;
    private final SimulationSessionRepository sessionRepository;
    private final EngineStatusService engineStatus;
    private final SimulationExecutionService executionService;
    private final ModelVersionMapper modelMapper;
    private final SessionMapper sessionMapper;

    /** Kết quả kiểm tra sẵn sàng (nội bộ): model dùng được + lý do không chạy được. */
    private record Check(AiModelVersion model, String reason, boolean engineReachable) {
        boolean available() {
            return reason == null;
        }
    }

    @Override
    public AvailabilityResponse availability(String modelVersionId) {
        Check check = check(modelVersionId, engineStatus.current());
        return new AvailabilityResponse(check.available(), check.reason(), modelMapper.toRef(check.model()),
                check.engineReachable());
    }

    @Override
    public SessionResponse run(JwtUserPrincipal user, String scenarioId, RunRequest request) {
        SimulationScenario scenario = scenarioRepository.findById(scenarioId)
                .orElseThrow(() -> AppException.notFound(MessageKeys.SCENARIO_NOT_FOUND));
        if (!SecurityUtils.canAccess(user, scenario.getCreatedBy())) {
            throw AppException.unauthorized(MessageKeys.FORBIDDEN);
        }
        String modelVersionId = request == null ? null : request.modelVersionId();
        Check check = check(modelVersionId, engineStatus.current());
        if (!check.available() && !SimulationStatuses.REASON_NO_MODEL.equals(check.reason())) {
            // Kết quả cache có thể cũ (engine vừa khởi động lại): kiểm tra lại engine một lần trước khi từ chối.
            check = check(modelVersionId, engineStatus.refresh());
        }
        if (SimulationStatuses.REASON_NO_MODEL.equals(check.reason())) {
            throw AppException.conflict(MessageKeys.MODEL_UNAVAILABLE);
        }
        if (!check.available()) {
            throw AppException.serviceUnavailable(MessageKeys.ENGINE_UNAVAILABLE);
        }

        AiModelVersion model = check.model();
        SimulationScenario.ScenarioPeriod period = scenario.getPeriod();
        SimulationSession session = SimulationSession.builder()
                .scenarioId(scenario.getId())
                .scenarioName(scenario.getName())
                .runBy(user.userId())
                .modelVersionId(model.getId())
                .modelName(model.getName())
                .modelVersion(model.getVersion())
                .status(SimulationStatuses.SESSION_QUEUED)
                .progress(0)
                .forecastHours(period.getHours())
                .note(request == null || request.note() == null || request.note().isBlank() ? null : request.note().trim())
                .regionCodes(scenario.getRegionCodes())
                .periodStart(period.getStart())
                .periodEnd(period.getEnd())
                .adjustedParams(scenario.getAdjustedParams())
                .mode(ScenarioMapper.mode(scenario.getMode()))
                .areaAdjustments(areaAdjustments(scenario))
                .event(scenario.getEvent())
                .createdAt(Instant.now())
                .build();
        session = sessionRepository.insert(session);
        try {
            executionService.execute(session.getId());
        } catch (TaskRejectedException e) {
            log.warn("Hàng đợi mô phỏng đầy, bỏ phiên {}", session.getId());
            sessionRepository.deleteById(session.getId());
            throw AppException.serviceUnavailable(MessageKeys.QUEUE_FULL);
        }
        return sessionMapper.toResponse(session, scenario.getName(), null);
    }

    private Check check(String modelVersionId, EngineHealth health) {
        Optional<AiModelVersion> model = modelVersionId == null || modelVersionId.isBlank()
                ? modelRepository.findFirstByPurposeAndStatusOrderByDeployedAtDesc(DataConstants.PURPOSE_SIMULATION,
                DataConstants.MODEL_DEPLOYED)
                : modelRepository.findById(modelVersionId.trim())
                .filter(m -> DataConstants.PURPOSE_SIMULATION.equals(m.getPurpose()));
        if (model.isEmpty()) {
            return new Check(null, SimulationStatuses.REASON_NO_MODEL, health.reachable());
        }
        if (!health.reachable()) {
            return new Check(model.get(), SimulationStatuses.REASON_ENGINE_DOWN, false);
        }
        if (!health.isLoaded(model.get().getId())) {
            return new Check(model.get(), SimulationStatuses.REASON_MODEL_NOT_LOADED, true);
        }
        return new Check(model.get(), null, true);
    }

    /** Tham số riêng của các vùng tự vẽ có điều chỉnh (gửi ai-engine trong adjustments.areas). */
    private static List<SimulationSession.AreaAdjustment> areaAdjustments(SimulationScenario scenario) {
        if (scenario.getCustomAreas() == null) {
            return List.of();
        }
        return scenario.getCustomAreas().stream()
                .filter(a -> a.getAdjustedParams() != null && !a.getAdjustedParams().isEmpty())
                .map(a -> SimulationSession.AreaAdjustment.builder()
                        .name(a.getName())
                        .regionCodes(a.getAffectedRegionCodes())
                        .params(a.getAdjustedParams())
                        .build())
                .collect(Collectors.toList());
    }
}
