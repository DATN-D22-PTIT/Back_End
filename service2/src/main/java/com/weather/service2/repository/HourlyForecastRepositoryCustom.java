package com.weather.service2.repository;

import com.weather.service2.model.HourlyForecast;
import com.weather.service2.repository.support.BulkResult;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface HourlyForecastRepositoryCustom {

    /** Upsert theo khóa unique (regionCode, forecastTime, issuedAt, sourceType, sourceCode, modelVersionId). */
    BulkResult upsertAll(List<HourlyForecast> forecasts);

    /** issuedAt mới nhất của một nguồn cho vùng (dùng để biết dữ liệu còn mới hay không). */
    Optional<Instant> latestIssuedAt(String regionCode, String sourceType, String sourceCode);

    /** Xóa dự báo cũ của một nguồn (issuedAt < before) để giữ collection gọn sau mỗi lượt nạp. */
    long deleteOlderThan(String regionCode, String sourceType, String sourceCode, Instant before);
}
