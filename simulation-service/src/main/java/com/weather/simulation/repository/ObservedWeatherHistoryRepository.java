package com.weather.simulation.repository;

import com.weather.simulation.model.ObservedWeatherHistory;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Đọc time-series observed_weather_history (service2 / script backfill ghi). */
public interface ObservedWeatherHistoryRepository extends MongoRepository<ObservedWeatherHistory, ObjectId>,
        ObservedWeatherHistoryRepositoryCustom {
}
