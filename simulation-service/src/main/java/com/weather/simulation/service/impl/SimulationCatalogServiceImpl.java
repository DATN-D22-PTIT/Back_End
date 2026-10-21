package com.weather.simulation.service.impl;

import com.weather.simulation.config.AppProperties;
import com.weather.simulation.dto.response.ClimateZoneResponse;
import com.weather.simulation.dto.response.SimulationLimitsResponse;
import com.weather.simulation.dto.response.SimulationParamResponse;
import com.weather.simulation.mapper.SimulationCatalogMapper;
import com.weather.simulation.repository.MeteorologicalZoneRepository;
import com.weather.simulation.service.SimulationCatalogService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class SimulationCatalogServiceImpl implements SimulationCatalogService {

    private final AppProperties props;
    private final MeteorologicalZoneRepository zoneRepository;
    private final SimulationCatalogMapper mapper;

    @Override
    public List<SimulationParamResponse> params() {
        return props.getSimulation().getParams().stream().map(mapper::toParam).toList();
    }

    @Override
    public SimulationLimitsResponse limits() {
        return mapper.toLimits(props.getSimulation().getLimits());
    }

    @Override
    public List<ClimateZoneResponse> zones() {
        return zoneRepository.findAll(Sort.by(Sort.Direction.ASC, "_id")).stream().map(mapper::toZone).toList();
    }
}
