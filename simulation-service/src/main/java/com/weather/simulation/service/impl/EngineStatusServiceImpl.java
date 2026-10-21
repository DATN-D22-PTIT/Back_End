package com.weather.simulation.service.impl;

import com.weather.simulation.client.AiEngineClient;
import com.weather.simulation.client.dto.EngineHealth;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.service.EngineStatusService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class EngineStatusServiceImpl implements EngineStatusService {

    private final AiEngineClient client;
    private final AppProperties props;

    private volatile EngineHealth cached;

    @Override
    public EngineHealth current() {
        EngineHealth h = cached;
        if (h != null && h.checkedAt().plus(props.getAiEngine().getHealthCacheTtl()).isAfter(Instant.now())) {
            return h;
        }
        return refresh();
    }

    @Override
    public EngineHealth refresh() {
        EngineHealth h = client.health();
        cached = h;
        return h;
    }

    @Override
    public void invalidate() {
        cached = null;
    }
}
