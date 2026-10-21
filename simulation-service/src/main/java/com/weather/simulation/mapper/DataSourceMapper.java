package com.weather.simulation.mapper;

import com.weather.simulation.dto.response.DataSourceResponse;
import com.weather.simulation.model.WeatherDataSource;
import com.weather.simulation.repository.support.LastIngestion;
import org.springframework.stereotype.Component;

/** Nguồn dữ liệu -> DTO. */
@Component
public class DataSourceMapper {

    public DataSourceResponse toResponse(WeatherDataSource s, boolean syncSupported, LastIngestion last) {
        DataSourceResponse.LastIngestion lastIngestion = last == null ? null
                : new DataSourceResponse.LastIngestion(last.collectedAt(), last.status());
        return new DataSourceResponse(s.getId(), s.getName(), s.getType(), s.getConnectionMethod(), s.getEndpointUrl(),
                s.getCoverageArea(), s.getConfig(), s.getStatus(), s.getLastSyncAt(), syncSupported, lastIngestion,
                s.getCreatedAt(), s.getUpdatedAt());
    }
}
