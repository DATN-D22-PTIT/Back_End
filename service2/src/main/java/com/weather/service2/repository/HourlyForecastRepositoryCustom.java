package com.weather.service2.repository;

import com.weather.service2.model.HourlyForecast;
import com.weather.service2.repository.support.BulkResult;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface HourlyForecastRepositoryCustom {

    /** Upsert theo khóa unique (regionCode, forecastTime, issuedAt, sourceType, sourceCode, modelVersionId). */
    BulkResult upsertAll(List<HourlyForecast> forecasts);

    /**
     * Lượt phát hành mới nhất của một nguồn cho vùng (issuedAt + metricsVersion, projection): dùng để biết dữ liệu còn mới
     * và đúng phiên bản bộ chỉ số hay không.
     */
    Optional<LatestIssue> latestIssue(String regionCode, String sourceType, String sourceCode);

    /** Xóa dự báo cũ của một nguồn (issuedAt < before) để giữ collection gọn sau mỗi lượt nạp. */
    long deleteOlderThan(String regionCode, String sourceType, String sourceCode, Instant before);

    /** Lượt phát hành mới nhất: metricsVersion null = phiên bản 1 (constant/MetricsSchema). */
    record LatestIssue(Instant issuedAt, Integer metricsVersion) {
    }
}
