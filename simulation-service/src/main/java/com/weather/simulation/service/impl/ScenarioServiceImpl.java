package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.component.RegionLookup;
import com.weather.simulation.component.SimulationRules;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.dto.request.ScenarioRequest;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.dto.response.ScenarioResponse;
import com.weather.simulation.mapper.ScenarioMapper;
import com.weather.simulation.model.MeteorologicalZone;
import com.weather.simulation.model.SimulationScenario;
import com.weather.simulation.model.SimulationSession;
import com.weather.simulation.repository.AdministrativeBoundaryRepository;
import com.weather.simulation.repository.MeteorologicalZoneRepository;
import com.weather.simulation.repository.SimulationEvaluationRepository;
import com.weather.simulation.repository.SimulationResultRepository;
import com.weather.simulation.repository.SimulationScenarioRepository;
import com.weather.simulation.repository.SimulationSessionRepository;
import com.weather.simulation.service.ScenarioService;
import com.weather.simulation.util.GeoJsonUtils;
import com.weather.simulation.util.PagingUtils;
import com.weather.simulation.util.SecurityUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

@Slf4j
@Service
@RequiredArgsConstructor
public class ScenarioServiceImpl implements ScenarioService {

    private final AppProperties props;
    private final SimulationRules rules;
    private final RegionLookup regions;
    private final AdministrativeBoundaryRepository boundaryRepository;
    private final MeteorologicalZoneRepository zoneRepository;
    private final SimulationScenarioRepository scenarioRepository;
    private final SimulationSessionRepository sessionRepository;
    private final SimulationResultRepository resultRepository;
    private final SimulationEvaluationRepository evaluationRepository;
    private final ScenarioMapper mapper;

    /** Vùng đã phân giải: các tỉnh bao phủ và vùng tự vẽ đã chuẩn hóa. */
    private record ResolvedArea(String type, String regionCode, String zoneCode,
                                List<SimulationScenario.CustomArea> customAreas, List<String> regionCodes) {
    }

    @Override
    public ScenarioResponse create(JwtUserPrincipal user, ScenarioRequest request) {
        Instant now = Instant.now();
        SimulationScenario scenario = SimulationScenario.builder()
                .createdBy(user.userId())
                .status(SimulationStatuses.SCENARIO_READY)
                .createdAt(now)
                .build();
        apply(scenario, request, now);
        return mapper.toResponse(scenarioRepository.insert(scenario));
    }

    @Override
    public PageResponse<ScenarioResponse> list(JwtUserPrincipal user, boolean all, Integer page, Integer size) {
        if (all && !SecurityUtils.isAdmin(user)) {
            throw AppException.unauthorized(MessageKeys.FORBIDDEN);
        }
        Pageable pageable = PagingUtils.pageable(page, size, props.getPaging(), Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<SimulationScenario> result = all ? scenarioRepository.findAll(pageable)
                : scenarioRepository.findByCreatedBy(user.userId(), pageable);
        return PagingUtils.page(result.getContent().stream().map(mapper::toResponse).toList(), pageable,
                result.getTotalElements());
    }

    @Override
    public ScenarioResponse get(JwtUserPrincipal user, String id) {
        return mapper.toResponse(load(user, id));
    }

    @Override
    public ScenarioResponse update(JwtUserPrincipal user, String id, ScenarioRequest request) {
        SimulationScenario scenario = load(user, id);
        if (scenario.getEvent() != null) {
            throw AppException.badRequest(MessageKeys.EVENT_NOT_EDITABLE);
        }
        apply(scenario, request, Instant.now());
        return mapper.toResponse(scenarioRepository.save(scenario));
    }

    @Override
    public void delete(JwtUserPrincipal user, String id) {
        SimulationScenario scenario = load(user, id);
        List<String> sessionIds = sessionRepository.findByScenarioId(scenario.getId()).stream()
                .map(SimulationSession::getId).toList();
        if (!sessionIds.isEmpty()) {
            long evaluations = evaluationRepository.deleteBySessionIdIn(sessionIds);
            long results = resultRepository.deleteBySessionIds(sessionIds);
            sessionRepository.deleteByIds(sessionIds);
            log.info("Xóa kịch bản {}: {} phiên, {} kết quả, {} đánh giá", scenario.getId(), sessionIds.size(), results,
                    evaluations);
        }
        scenarioRepository.deleteById(scenario.getId());
    }

    /** Kịch bản theo id, kiểm tra quyền (chủ sở hữu hoặc ADMIN). */
    private SimulationScenario load(JwtUserPrincipal user, String id) {
        SimulationScenario scenario = scenarioRepository.findById(id)
                .orElseThrow(() -> AppException.notFound(MessageKeys.SCENARIO_NOT_FOUND));
        if (!SecurityUtils.canAccess(user, scenario.getCreatedBy())) {
            throw AppException.unauthorized(MessageKeys.FORBIDDEN);
        }
        return scenario;
    }

    /** Kiểm tra request và chép vào kịch bản (dùng chung cho tạo / sửa). */
    private void apply(SimulationScenario scenario, ScenarioRequest request, Instant now) {
        Map<String, Double> params = rules.params(request.adjustedParams());
        SimulationRules.Period period = rules.period(request.period().start(), request.period().hours());
        ResolvedArea area = resolveArea(request.area());
        rules.checkRegionCount(area.regionCodes());

        scenario.setName(request.name().trim());
        scenario.setDescription(request.description() == null || request.description().isBlank() ? null
                : request.description().trim());
        scenario.setAreaType(area.type());
        scenario.setTargetRegionCode(area.regionCode());
        scenario.setTargetZoneCode(area.zoneCode());
        scenario.setCustomAreas(area.customAreas());
        scenario.setRegionCodes(area.regionCodes());
        scenario.setPeriod(SimulationScenario.ScenarioPeriod.builder()
                .start(period.start()).end(period.end()).hours(period.hours()).build());
        scenario.setAdjustedParams(params);
        scenario.setMode(request.mode() == null ? SimulationStatuses.MODE_SHOCK : request.mode());
        scenario.setUpdatedAt(now);
    }

    private ResolvedArea resolveArea(ScenarioRequest.Area area) {
        return switch (area.type()) {
            case SimulationStatuses.AREA_PROVINCE -> {
                String code = trim(area.regionCode());
                if (code == null) {
                    throw AppException.badRequest(MessageKeys.AREA_INVALID);
                }
                if (regions.province(code).isEmpty()) {
                    throw AppException.badRequest(MessageKeys.REGION_UNKNOWN, code);
                }
                yield new ResolvedArea(SimulationStatuses.AREA_PROVINCE, code, null, List.of(), List.of(code));
            }
            case SimulationStatuses.AREA_ZONE -> {
                String code = trim(area.zoneCode());
                if (code == null) {
                    throw AppException.badRequest(MessageKeys.AREA_INVALID);
                }
                MeteorologicalZone zone = zoneRepository.findById(code)
                        .orElseThrow(() -> AppException.badRequest(MessageKeys.ZONE_UNKNOWN, code));
                List<String> codes = zone.getRegionCodes() == null ? List.of()
                        : List.copyOf(new TreeSet<>(zone.getRegionCodes()));
                yield new ResolvedArea(SimulationStatuses.AREA_ZONE, null, code, List.of(), codes);
            }
            case SimulationStatuses.AREA_CUSTOM -> resolveCustom(area.customAreas());
            default -> throw AppException.badRequest(MessageKeys.AREA_INVALID);
        };
    }

    private ResolvedArea resolveCustom(List<ScenarioRequest.CustomArea> requested) {
        if (requested == null || requested.isEmpty()) {
            throw AppException.badRequest(MessageKeys.AREA_INVALID);
        }
        int max = props.getSimulation().getMaxCustomAreas();
        if (requested.size() > max) {
            throw AppException.badRequest(MessageKeys.AREA_TOO_MANY, max);
        }
        List<SimulationScenario.CustomArea> areas = new ArrayList<>();
        TreeSet<String> all = new TreeSet<>();
        for (ScenarioRequest.CustomArea a : requested) {
            Map<String, Object> polygon;
            List<String> codes;
            try {
                polygon = GeoJsonUtils.normalizePolygon(a.polygon());
                codes = boundaryRepository.findIntersectingCodes(SimulationStatuses.LEVEL_PROVINCE, polygon);
            } catch (IllegalArgumentException e) {
                throw AppException.badRequest(MessageKeys.AREA_POLYGON_INVALID);
            }
            if (codes.isEmpty()) {
                throw AppException.badRequest(MessageKeys.AREA_EMPTY);
            }
            Map<String, Double> params = rules.params(a.adjustedParams());
            areas.add(SimulationScenario.CustomArea.builder()
                    .name(trim(a.name()))
                    .polygon(polygon)
                    .affectedRegionCodes(codes)
                    .adjustedParams(params)
                    .build());
            all.addAll(codes);
        }
        return new ResolvedArea(SimulationStatuses.AREA_CUSTOM, null, null, areas, List.copyOf(all));
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
