package com.weather.simulation.service.impl;

import java.util.ArrayList;
import java.util.TreeMap;
import java.time.LocalDate;
import com.weather.simulation.model.MetricValues;
import com.weather.simulation.constant.MeteoStandards;
import com.weather.simulation.dto.response.SevereColdResponse;
import com.weather.commons.exception.AppException;
import com.weather.commons.i18n.Messages;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.component.RegionLookup;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.dto.response.RegionResultResponse;
import com.weather.simulation.dto.response.RegionSeriesResponse;
import com.weather.simulation.dto.response.SessionResponse;
import com.weather.simulation.mapper.SessionMapper;
import com.weather.simulation.model.SimulationResult;
import com.weather.simulation.model.SimulationScenario;
import com.weather.simulation.model.SimulationSession;
import com.weather.simulation.repository.SimulationEvaluationRepository;
import com.weather.simulation.repository.SimulationResultRepository;
import com.weather.simulation.repository.SimulationScenarioRepository;
import com.weather.simulation.repository.SimulationSessionRepository;
import com.weather.simulation.service.SessionService;
import com.weather.simulation.util.PagingUtils;
import com.weather.simulation.util.SecurityUtils;
import com.weather.simulation.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SessionServiceImpl implements SessionService {

    private static final int HOURS_PER_DAY = 24;

    private final AppProperties props;
    private final SimulationSessionRepository sessionRepository;
    private final SimulationScenarioRepository scenarioRepository;
    private final SimulationResultRepository resultRepository;
    private final SimulationEvaluationRepository evaluationRepository;
    private final RegionLookup regions;
    private final SessionMapper mapper;
    private final Messages messages;

    @Override
    public PageResponse<SessionResponse> list(JwtUserPrincipal user, String scenarioId, String status, boolean all,
                                              Integer page, Integer size) {
        if (all && !SecurityUtils.isAdmin(user)) {
            throw AppException.unauthorized(MessageKeys.FORBIDDEN);
        }
        String st = status == null || status.isBlank() ? null : status.trim().toUpperCase();
        if (st != null && !SimulationStatuses.SESSION_ALL.contains(st)) {
            throw AppException.badRequest(MessageKeys.SESSION_STATUS_INVALID);
        }
        Pageable pageable = PagingUtils.pageable(page, size, props.getPaging());
        Page<SimulationSession> result = sessionRepository.search(all ? null : user.userId(),
                scenarioId == null || scenarioId.isBlank() ? null : scenarioId.trim(), st, pageable);
        Map<String, String> names = scenarioNames(result.getContent());
        List<SessionResponse> items = result.getContent().stream()
                .map(s -> toResponse(s, names.get(s.getScenarioId())))
                .toList();
        return PagingUtils.page(items, pageable, result.getTotalElements());
    }

    @Override
    public SessionResponse get(JwtUserPrincipal user, String id) {
        SimulationSession s = load(user, id);
        String name = scenarioRepository.findById(s.getScenarioId()).map(SimulationScenario::getName).orElse(null);
        return toResponse(s, name);
    }

    @Override
    public SessionResponse updateNote(JwtUserPrincipal user, String id, String note) {
        SimulationSession s = load(user, id);
        String value = note == null || note.isBlank() ? null : note.trim();
        if (!sessionRepository.updateNote(s.getId(), value)) {
            throw AppException.notFound(MessageKeys.SESSION_NOT_FOUND);
        }
        s.setNote(value);
        String name = scenarioRepository.findById(s.getScenarioId()).map(SimulationScenario::getName).orElse(null);
        return toResponse(s, name);
    }

    @Override
    public void delete(JwtUserPrincipal user, String id) {
        SimulationSession s = load(user, id);
        List<String> ids = List.of(s.getId());
        // Xóa phiên trước: phiên đang chạy sẽ không ghi được COMPLETED và tự dọn kết quả của nó.
        sessionRepository.deleteByIds(ids);
        resultRepository.deleteBySessionIds(ids);
        evaluationRepository.deleteBySessionIdIn(ids);
    }

    @Override
    public List<Instant> timeline(JwtUserPrincipal user, String id) {
        return resultRepository.findTimeline(load(user, id).getId());
    }

    @Override
    public List<RegionResultResponse> resultsAt(JwtUserPrincipal user, String id, Instant time) {
        SimulationSession s = load(user, id);
        Instant t = time;
        if (t == null) {
            List<Instant> timeline = resultRepository.findTimeline(s.getId());
            if (timeline.isEmpty()) {
                return List.of();
            }
            t = timeline.get(0);
        }
        List<SimulationResult> results = resultRepository.findBySessionIdAndForecastHourOrderByRegionCodeAsc(s.getId(),
                TimeUtils.hourFloor(t));
        Map<String, String> names = regions.names(results.stream().map(SimulationResult::getRegionCode).toList());
        return results.stream().map(r -> mapper.toRegionResult(r, names.get(r.getRegionCode()))).toList();
    }

    @Override
    public RegionSeriesResponse regionSeries(JwtUserPrincipal user, String id, String regionCode) {
        SimulationSession s = load(user, id);
        // Có kết quả cho mọi tỉnh đã gửi engine (không chỉ các tỉnh của kịch bản).
        List<SimulationResult> results = resultRepository.findBySessionIdAndRegionCodeOrderByForecastHourAsc(s.getId(),
                regionCode);
        if (results.isEmpty()) {
            throw AppException.notFound(MessageKeys.RESULT_NOT_FOUND);
        }
        String name = regions.names(List.of(regionCode)).get(regionCode);
        return mapper.toRegionSeries(regionCode, name, results);
    }

    @Override
    public SevereColdResponse severeCold(JwtUserPrincipal user, String id) {
        SimulationSession s = load(user, id);
        Map<LocalDate, Map<String, List<SimulationResult>>> byDay = resultRepository
                .findBySessionIdOrderByRegionCodeAscForecastHourAsc(s.getId()).stream()
                .filter(r -> temp(r.getBaselineMetrics()) != null && temp(r.getPredictedMetrics()) != null)
                .collect(Collectors.groupingBy(r -> LocalDate.ofInstant(r.getForecastHour(), MeteoStandards.ZONE),
                        TreeMap::new,
                        Collectors.groupingBy(SimulationResult::getRegionCode, TreeMap::new, Collectors.toList())));
        Map<String, String> names = regions.names(regions.provinces().keySet());
        List<SevereColdResponse.Day> days = new ArrayList<>();
        byDay.forEach((date, byRegion) -> {
            List<SevereColdResponse.Region> rows = byRegion.entrySet().stream()
                    .filter(e -> e.getValue().size() == HOURS_PER_DAY)
                    .map(e -> severeColdRegion(e.getKey(), names.get(e.getKey()), e.getValue()))
                    .toList();
            if (!rows.isEmpty()) {
                days.add(new SevereColdResponse.Day(date,
                        (int) rows.stream().filter(SevereColdResponse.Region::baselineSevere).count(),
                        (int) rows.stream().filter(SevereColdResponse.Region::predictedSevere).count(),
                        rows.stream().filter(r -> r.baselineSevere() || r.predictedSevere()).toList()));
            }
        });
        return new SevereColdResponse(MeteoStandards.SEVERE_COLD_DAILY_MEAN, days);
    }

    private static SevereColdResponse.Region severeColdRegion(String code, String name, List<SimulationResult> hours) {
        double base = hours.stream().mapToDouble(r -> temp(r.getBaselineMetrics())).average().orElseThrow();
        double predicted = hours.stream().mapToDouble(r -> temp(r.getPredictedMetrics())).average().orElseThrow();
        return new SevereColdResponse.Region(code, name, base, predicted, base < MeteoStandards.SEVERE_COLD_DAILY_MEAN,
                predicted < MeteoStandards.SEVERE_COLD_DAILY_MEAN);
    }

    private static Double temp(MetricValues m) {
        return m == null ? null : m.temp();
    }

    @Override
    public long failStaleSessions() {
        Instant now = Instant.now();
        return sessionRepository.failStale(now.minus(props.getSimulation().getStaleAfter()), MessageKeys.RUN_INTERRUPTED,
                null, now);
    }

    /** Phiên theo id, kiểm tra quyền (người chạy hoặc ADMIN). */
    private SimulationSession load(JwtUserPrincipal user, String id) {
        SimulationSession s = sessionRepository.findById(id)
                .orElseThrow(() -> AppException.notFound(MessageKeys.SESSION_NOT_FOUND));
        if (!SecurityUtils.canAccess(user, s.getRunBy())) {
            throw AppException.unauthorized(MessageKeys.FORBIDDEN);
        }
        return s;
    }

    private SessionResponse toResponse(SimulationSession s, String scenarioName) {
        return mapper.toResponse(s, scenarioName, errorMessage(s));
    }

    /** Thông báo lỗi đã dịch theo Accept-Language, kèm chi tiết kỹ thuật nếu có. */
    private String errorMessage(SimulationSession s) {
        if (s.getErrorCode() == null) {
            return s.getErrorMessage();
        }
        String text = messages.get(s.getErrorCode());
        return s.getErrorMessage() == null ? text : text + " (" + s.getErrorMessage() + ")";
    }

    private Map<String, String> scenarioNames(List<SimulationSession> sessions) {
        Set<String> ids = sessions.stream().map(SimulationSession::getScenarioId).collect(Collectors.toSet());
        Map<String, String> out = new HashMap<>();
        scenarioRepository.findAllById(ids).forEach(sc -> out.put(sc.getId(), sc.getName()));
        return out;
    }
}
