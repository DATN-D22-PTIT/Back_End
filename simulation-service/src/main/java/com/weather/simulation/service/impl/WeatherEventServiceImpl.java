package com.weather.simulation.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.client.AiEngineClient;
import com.weather.simulation.client.dto.EngineEvent;
import com.weather.simulation.component.RegionLookup;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.MessageKeys;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.dto.request.EventRunRequest;
import com.weather.simulation.dto.request.RunRequest;
import com.weather.simulation.dto.response.EventCatalogResponse;
import com.weather.simulation.dto.response.SessionResponse;
import com.weather.simulation.exception.AiEngineException;
import com.weather.simulation.mapper.SimulationCatalogMapper;
import com.weather.simulation.model.EventForcing;
import com.weather.simulation.model.SimulationScenario;
import com.weather.simulation.repository.SimulationScenarioRepository;
import com.weather.simulation.service.SimulationRunService;
import com.weather.simulation.service.WeatherEventService;
import com.weather.simulation.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;

@Service
@RequiredArgsConstructor
public class WeatherEventServiceImpl implements WeatherEventService {

    private final AppProperties props;
    private final AiEngineClient engine;
    private final RegionLookup regions;
    private final SimulationScenarioRepository scenarioRepository;
    private final SimulationRunService runService;
    private final SimulationCatalogMapper mapper;

    @Override
    public EventCatalogResponse list() {
        return mapper.toEvents(props.getSimulation().getEventStrength(), events());
    }

    @Override
    public SessionResponse run(JwtUserPrincipal user, String eventId, EventRunRequest request) {
        EngineEvent event = events().stream().filter(e -> e.id().equals(eventId)).findFirst()
                .orElseThrow(() -> AppException.notFound(MessageKeys.EVENT_NOT_FOUND));
        AppProperties.EventStrength range = props.getSimulation().getEventStrength();
        double strength = request.strength();
        if (!(strength >= range.getMin() && strength <= range.getMax())) {
            throw AppException.badRequest(MessageKeys.EVENT_STRENGTH_OUT_OF_RANGE, range.getMin(), range.getMax());
        }
        Optional<SimulationScenario> existing = scenarioRepository
                .findFirstByCreatedByAndEventEventIdAndEventStrength(user.userId(), eventId, strength);
        SimulationScenario scenario = existing
                .orElseGet(() -> scenarioRepository.insert(scenario(user.userId(), event, strength, request.name())));
        try {
            return runService.run(user, scenario.getId(), new RunRequest(request.modelVersionId(), request.note()));
        } catch (AppException e) {
            // Không chạy được (chưa có model, hàng đợi đầy...): không để lại kịch bản vừa tạo.
            if (existing.isEmpty()) {
                scenarioRepository.deleteById(scenario.getId());
            }
            throw e;
        }
    }

    private List<EngineEvent> events() {
        try {
            return engine.events();
        } catch (AiEngineException e) {
            throw AppException.serviceUnavailable(MessageKeys.ENGINE_UNAVAILABLE);
        }
    }

    /** Kịch bản của một đợt: mọi tỉnh, thời gian cố định theo đợt, không có thông số điều chỉnh. */
    private SimulationScenario scenario(String userId, EngineEvent event, double strength, String name) {
        Instant now = Instant.now();
        return SimulationScenario.builder()
                .name(name == null || name.isBlank() ? event.id() + " x" + strength : name.trim())
                .createdBy(userId)
                .customAreas(List.of())
                .regionCodes(List.copyOf(new TreeSet<>(regions.provinces().keySet())))
                .period(SimulationScenario.ScenarioPeriod.builder().start(event.start())
                        .end(TimeUtils.plusHours(event.start(), event.hours())).hours(event.hours()).build())
                .adjustedParams(Map.of())
                .mode(SimulationStatuses.MODE_SHOCK)
                .event(EventForcing.builder().eventId(event.id()).type(event.type()).strength(strength).build())
                .status(SimulationStatuses.SCENARIO_READY)
                .createdAt(now)
                .updatedAt(now)
                .build();
    }
}
