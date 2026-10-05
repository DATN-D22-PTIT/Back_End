package com.weather.service1.repository;

import com.weather.service1.model.HourlyForecast;
import com.weather.service1.repository.support.BulkResult;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

/** Ghi hàng loạt, đọc lượt phát hành mới nhất và dọn lượt cũ của hourly_forecasts. */
public interface HourlyForecastRepositoryCustom {

    /**
     * Upsert theo khóa của ux_hourly_forecast (regionCode, forecastTime, issuedAt, sourceType, sourceCode; không có
     * modelVersionId): $set metrics, $setOnInsert createdAt. Một bulk không thứ tự; bản ghi bị MongoDB từ chối (vd. sai
     * validator) chỉ được ghi nhận trong kết quả.
     */
    BulkResult upsertAll(List<HourlyForecast> forecasts);

    /**
     * Lượt phát hành mới nhất (issuedAt lớn nhất) của từng vùng trong {@code regionCodes} theo một nguồn, chỉ lấy các giờ
     * forecastTime trong [from, to); sắp theo regionCode rồi forecastTime. Chỉ đọc regionCode, forecastTime, issuedAt, metrics.
     */
    List<HourlyForecast> findLatestIssuance(String sourceType, String sourceCode, Collection<String> regionCodes,
                                            Instant from, Instant to);

    /**
     * Mỗi vùng chỉ giữ {@code keep} lượt phát hành mới nhất của nguồn (tối thiểu 1), xóa các lượt cũ hơn trong một bulk.
     * Trả số bản ghi đã xóa.
     */
    long deleteOlderIssuances(String sourceType, String sourceCode, int keep);
}
