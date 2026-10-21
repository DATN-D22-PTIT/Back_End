package com.weather.simulation.repository;

import com.weather.simulation.model.HourlyForecast;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Đọc hourly_forecasts (service2 ghi). */
public interface HourlyForecastRepository extends MongoRepository<HourlyForecast, ObjectId>, HourlyForecastRepositoryCustom {
}
