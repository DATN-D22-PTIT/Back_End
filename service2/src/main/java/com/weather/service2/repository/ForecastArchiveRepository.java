package com.weather.service2.repository;

import com.weather.service2.model.ForecastArchive;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.Optional;

/** Truy cập forecast_archive (ghi bằng upsert theo (regionCode, issuedAt), không dùng save). */
public interface ForecastArchiveRepository extends MongoRepository<ForecastArchive, ObjectId>,
        ForecastArchiveRepositoryCustom {

    Optional<ForecastArchive> findByRegionCodeAndIssuedAt(String regionCode, Instant issuedAt);
}
