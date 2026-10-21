package com.weather.simulation.mapper;

import com.weather.simulation.config.AppProperties;
import com.weather.simulation.dto.response.ClimateZoneResponse;
import com.weather.simulation.dto.response.SimulationLimitsResponse;
import com.weather.simulation.dto.response.SimulationParamResponse;
import com.weather.simulation.model.MeteorologicalZone;
import org.springframework.stereotype.Component;

import java.util.List;

/** Cấu hình mô phỏng / vùng khí hậu -> DTO. */
@Component
public class SimulationCatalogMapper {

    public SimulationParamResponse toParam(AppProperties.Param p) {
        return new SimulationParamResponse(p.getKey(), p.getUnit(), p.getKind(), p.getMin(), p.getMax(), p.getStep(),
                p.getDefaultValue());
    }

    public SimulationLimitsResponse toLimits(AppProperties.Limits l) {
        return new SimulationLimitsResponse(l.getMaxHours(), l.getMaxPastDays(), l.getMaxFutureDays(), l.getMaxRegions());
    }

    public ClimateZoneResponse toZone(MeteorologicalZone z) {
        return new ClimateZoneResponse(z.getId(), z.getName(), z.getDescription(),
                z.getRegionCodes() == null ? List.of() : List.copyOf(z.getRegionCodes()));
    }
}
