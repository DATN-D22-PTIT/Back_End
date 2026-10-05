package com.weather.service1.repository;

import com.weather.service1.model.HourlyForecast;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.Optional;

/** Truy cập hourly_forecasts. */
public interface HourlyForecastRepository extends MongoRepository<HourlyForecast, String>, HourlyForecastRepositoryCustom {

    /** issuedAt của bản ghi phát hành mới nhất của một nguồn (chỉ đọc trường issuedAt). */
    Optional<IssuedAtView> findFirstBySourceTypeAndSourceCodeOrderByIssuedAtDesc(String sourceType, String sourceCode);

    /** Projection chỉ có issuedAt. */
    interface IssuedAtView {
        Instant getIssuedAt();
    }
}
