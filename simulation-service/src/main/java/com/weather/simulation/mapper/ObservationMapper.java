package com.weather.simulation.mapper;

import com.weather.simulation.dto.response.ObservationResponse;
import com.weather.simulation.model.MetricValues;
import com.weather.simulation.model.ObservedWeatherHistory;
import org.springframework.stereotype.Component;

/** Quan trắc (observed_weather_history) -> DTO. */
@Component
public class ObservationMapper {

    public ObservationResponse toResponse(ObservedWeatherHistory o, String regionName) {
        ObservedWeatherHistory.Meta meta = o.getMeta();
        MetricValues m = o.getMetrics() == null ? MetricValues.EMPTY : o.getMetrics();
        return new ObservationResponse(o.getObservedAt(), meta == null ? null : meta.getRegionCode(), regionName,
                meta == null ? null : meta.getGranularity(), meta == null ? null : meta.getSourceCode(),
                m.temp(), m.humidity(), m.precipitation(), m.windSpeed(), m.pressure(), m.cloudCover());
    }
}
