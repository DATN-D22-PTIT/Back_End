package com.weather.simulation.mapper;

import com.weather.simulation.dto.response.IngestionResponse;
import com.weather.simulation.dto.response.IngestionSummaryResponse;
import com.weather.simulation.model.RawWeatherIngestion;
import com.weather.simulation.repository.support.IngestionStats;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** Dữ liệu thu thập (raw_weather_ingestions) -> DTO. */
@Component
public class IngestionMapper {

    public IngestionResponse toResponse(RawWeatherIngestion i, String sourceName, String regionName) {
        return new IngestionResponse(i.getId(), i.getSourceCode(), sourceName, i.getDataType(), i.getRegionCode(),
                regionName, i.getCollectedAt(), i.getStatus(), i.getProcessedAt(), i.getErrorMessage(), i.getDataPath());
    }

    public IngestionSummaryResponse toSummary(IngestionStats stats, Map<String, String> sourceNames) {
        List<IngestionSummaryResponse.SourceSummary> bySource = stats.bySource().stream()
                .map(s -> new IngestionSummaryResponse.SourceSummary(s.sourceCode(), sourceNames.get(s.sourceCode()),
                        s.total(), s.failed(), s.lastCollectedAt()))
                .toList();
        return new IngestionSummaryResponse(stats.total(), stats.byStatus(), bySource);
    }
}
