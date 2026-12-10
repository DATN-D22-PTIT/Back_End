package com.weather.simulation.mapper;

import com.weather.simulation.model.EventForcing;
import com.weather.simulation.dto.response.EventForcingResponse;
import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.dto.response.ScenarioResponse;
import com.weather.simulation.model.SimulationScenario;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Kịch bản mô phỏng -> DTO. */
@Component
public class ScenarioMapper {

    public ScenarioResponse toResponse(SimulationScenario s) {
        List<ScenarioResponse.CustomArea> areas = s.getCustomAreas() == null ? List.of() : s.getCustomAreas().stream()
                .map(a -> new ScenarioResponse.CustomArea(a.getName(), a.getPolygon(),
                        a.getAffectedRegionCodes() == null ? List.of() : a.getAffectedRegionCodes(),
                        a.getAdjustedParams() == null ? Map.of() : a.getAdjustedParams()))
                .toList();
        ScenarioResponse.Area area = new ScenarioResponse.Area(s.getAreaType(), s.getTargetRegionCode(),
                s.getTargetZoneCode(), areas);
        SimulationScenario.ScenarioPeriod p = s.getPeriod();
        ScenarioResponse.Period period = p == null ? null : new ScenarioResponse.Period(p.getStart(), p.getEnd(), p.getHours());
        return new ScenarioResponse(s.getId(), s.getName(), s.getDescription(), area, period,
                s.getAdjustedParams() == null ? Map.of() : s.getAdjustedParams(), mode(s.getMode()),
                s.getRegionCodes() == null ? List.of() : s.getRegionCodes(),
                s.getStatus(), event(s.getEvent()), s.getCreatedBy(), s.getCreatedAt(), s.getUpdatedAt());
    }

    public static EventForcingResponse event(EventForcing e) {
        return e == null ? null : new EventForcingResponse(e.getEventId(), e.getType(), e.getStrength());
    }

    /** Kịch bản / phiên tạo trước khi có trường mode = SHOCK. */
    public static String mode(String mode) {
        return mode == null ? SimulationStatuses.MODE_SHOCK : mode;
    }
}
