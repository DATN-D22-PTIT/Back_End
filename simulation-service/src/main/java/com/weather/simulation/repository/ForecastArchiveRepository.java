package com.weather.simulation.repository;

import com.weather.simulation.model.ForecastArchive;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Đọc forecast_archive (service2 ghi). */
public interface ForecastArchiveRepository extends MongoRepository<ForecastArchive, ObjectId>,
        ForecastArchiveRepositoryCustom {
}
