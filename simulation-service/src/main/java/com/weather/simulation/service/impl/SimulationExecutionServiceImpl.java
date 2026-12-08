package com.weather.simulation.service.impl;

import com.weather.simulation.client.AiEngineClient;
import com.weather.simulation.client.dto.EngineHourValues;
import com.weather.simulation.client.dto.EngineSimulateRequest;
import com.weather.simulation.client.dto.EngineSimulateResponse;
import com.weather.simulation.component.RegionLookup;
import com.weather.simulation.component.SimulationRules;
import com.weather.simulation.config.AsyncConfig;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.exception.AiEngineException;
import com.weather.simulation.mapper.MetricsMapper;
import com.weather.simulation.model.AdministrativeBoundary;
import com.weather.simulation.model.BaselinePoint;
import com.weather.simulation.model.MetricValues;
import com.weather.simulation.model.SimulationResult;
import com.weather.simulation.model.SimulationSession;
import com.weather.simulation.repository.SimulationResultRepository;
import com.weather.simulation.repository.SimulationSessionRepository;
import com.weather.simulation.service.BaselineService;
import com.weather.simulation.service.SimulationExecutionService;
import com.weather.simulation.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class SimulationExecutionServiceImpl implements SimulationExecutionService {

    /** Độ dài tối đa của chi tiết lỗi lưu trong phiên. */
    private static final int MAX_ERROR_LENGTH = 500;

    private final SimulationSessionRepository sessionRepository;
    private final SimulationResultRepository resultRepository;
    private final BaselineService baselineService;
    private final RegionLookup regions;
    private final SimulationRules rules;
    private final AiEngineClient engine;
    private final MetricsMapper metricsMapper;

    @Override
    @Async(AsyncConfig.SIMULATION_EXECUTOR)
    public void execute(String sessionId) {
        try {
            runSession(sessionId);
        } catch (AiEngineException e) {
            String code = switch (e.getKind()) {
                case UNREACHABLE, MODEL_UNAVAILABLE -> MessageKeys.ENGINE_UNAVAILABLE;
                case REJECTED, ENGINE_ERROR -> MessageKeys.RUN_ENGINE_ERROR;
            };
            log.warn("Phiên mô phỏng {} lỗi ai-engine: {}", sessionId, e.getMessage());
            fail(sessionId, code, e.getMessage());
        } catch (RuntimeException e) {
            log.error("Phiên mô phỏng {} lỗi", sessionId, e);
            fail(sessionId, MessageKeys.RUN_FAILED, e.toString());
        }
    }

    private void runSession(String sessionId) {
        SimulationSession session = sessionRepository.findById(sessionId).orElse(null);
        if (session == null || !sessionRepository.markRunning(sessionId, SimulationStatuses.PROGRESS_STARTED, Instant.now())) {
            log.info("Bỏ qua phiên {}: không còn ở trạng thái QUEUED", sessionId);
            return;
        }
        Instant start = session.getPeriodStart();
        int hours = session.getForecastHours();
        List<String> codes = session.getRegionCodes();

        Map<String, List<BaselinePoint>> baseline = baselineService.loadBaseline(codes, start, hours);
        if (!sessionRepository.updateProgress(sessionId, SimulationStatuses.PROGRESS_BASELINE)) {
            return;
        }

        EngineSimulateResponse response = engine.simulate(buildRequest(session, baseline));
        if (!sessionRepository.updateProgress(sessionId, SimulationStatuses.PROGRESS_ENGINE_DONE)) {
            return;
        }

        List<SimulationResult> results = buildResults(session, baseline, response);
        if (results.isEmpty()) {
            fail(sessionId, MessageKeys.RUN_EMPTY_RESULT, null);
            return;
        }
        resultRepository.insert(results);
        if (!sessionRepository.markCompleted(sessionId, Instant.now())) {
            // Phiên bị xóa / đánh dấu lỗi trong lúc chạy: bỏ kết quả mồ côi.
            resultRepository.deleteBySessionIds(List.of(sessionId));
            return;
        }
        log.info("Phiên mô phỏng {} xong: {} kết quả", sessionId, results.size());
    }

    private EngineSimulateRequest buildRequest(SimulationSession session, Map<String, List<BaselinePoint>> baseline) {
        Map<String, AdministrativeBoundary> boundaries = regions.find(session.getRegionCodes());
        List<EngineSimulateRequest.Region> regionList = new ArrayList<>();
        for (String code : session.getRegionCodes()) {
            AdministrativeBoundary b = boundaries.get(code);
            Double lat = b == null || b.getCentroid() == null ? null : b.getCentroid().getY();
            Double lon = b == null || b.getCentroid() == null ? null : b.getCentroid().getX();
            List<EngineHourValues> hours = baseline.getOrDefault(code, List.of()).stream().map(metricsMapper::toEngine).toList();
            regionList.add(new EngineSimulateRequest.Region(code, lat, lon, b == null ? null : b.getAreaKm2(), hours));
        }
        // areas[].regionCodes phải nằm trong regions[] (engine trả 400 nếu không); params ghi đè global theo từng khóa.
        Set<String> inRequest = new HashSet<>(session.getRegionCodes());
        List<EngineSimulateRequest.Area> areas = session.getAreaAdjustments() == null ? List.of()
                : session.getAreaAdjustments().stream()
                .map(a -> new EngineSimulateRequest.Area(a.getRegionCodes() == null ? List.of()
                        : a.getRegionCodes().stream().filter(inRequest::contains).toList(), a.getParams()))
                .filter(a -> !a.regionCodes().isEmpty())
                .toList();
        return new EngineSimulateRequest(session.getId(), session.getModelVersionId(), session.getPeriodStart(),
                session.getForecastHours(), SimulationStatuses.STEP_HOURS, regionList,
                new EngineSimulateRequest.Adjustments(rules.withDefaults(session.getAdjustedParams()), areas));
    }

    /** Mỗi (tỉnh của phiên, giờ trong khoảng mô phỏng) mà engine trả về một bản kết quả kèm baseline đã gửi. */
    private List<SimulationResult> buildResults(SimulationSession session, Map<String, List<BaselinePoint>> baseline,
                                                EngineSimulateResponse response) {
        Set<String> codes = new HashSet<>(session.getRegionCodes());
        Instant from = session.getPeriodStart();
        Instant to = session.getPeriodEnd() != null ? session.getPeriodEnd()
                : from.plus(Duration.ofHours(session.getForecastHours()));
        Instant now = Instant.now();
        List<SimulationResult> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (EngineSimulateResponse.RegionResult region : response.results()) {
            if (region == null || !codes.contains(region.regionCode()) || region.hours() == null) {
                continue;
            }
            Map<Instant, BaselinePoint> base = new HashMap<>();
            baseline.getOrDefault(region.regionCode(), List.of()).forEach(p -> base.put(p.time(), p));
            for (EngineHourValues h : region.hours()) {
                if (h == null || h.time() == null) {
                    continue;
                }
                Instant t = TimeUtils.hourFloor(h.time());
                if (t.isBefore(from) || !t.isBefore(to) || !seen.add(region.regionCode() + '|' + t)) {
                    continue;
                }
                BaselinePoint b = base.get(t);
                out.add(SimulationResult.builder()
                        .sessionId(session.getId())
                        .regionCode(region.regionCode())
                        .forecastHour(t)
                        .predictedMetrics(metricsMapper.fromEngine(h))
                        .baselineMetrics(b == null ? MetricValues.EMPTY : b.metrics())
                        .baselineSource(b == null ? null : b.source())
                        .createdAt(now)
                        .build());
            }
        }
        return out;
    }

    private void fail(String sessionId, String code, String detail) {
        String message = detail == null ? null : detail.length() > MAX_ERROR_LENGTH ? detail.substring(0, MAX_ERROR_LENGTH)
                : detail;
        try {
            sessionRepository.markFailed(sessionId, code, message, Instant.now());
        } catch (RuntimeException e) {
            log.warn("Không ghi được trạng thái FAILED cho phiên {}: {}", sessionId, e.getMessage());
        }
    }
}
