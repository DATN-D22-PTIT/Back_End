package com.weather.service2.repository;

import com.weather.service2.model.RawWeatherIngestion;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập raw_weather_ingestions (chỉ thêm mới bằng insert). */
public interface RawWeatherIngestionRepository extends MongoRepository<RawWeatherIngestion, String> {
}
