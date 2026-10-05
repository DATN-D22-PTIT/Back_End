package com.weather.service2.repository;

import com.weather.service2.model.DailyForecast;
import com.weather.service2.repository.support.BulkResult;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface DailyForecastRepositoryCustom {

    BulkResult upsertAll(List<DailyForecast> forecasts);

    Optional<Instant> latestIssuedAt(String regionCode, String sourceType, String sourceCode);

    long deleteOlderThan(String regionCode, String sourceType, String sourceCode, Instant before);
}
