package com.weather.service1.repository;

import com.weather.service1.model.WeatherDataSource;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập weather_data_sources. */
public interface WeatherDataSourceRepository extends MongoRepository<WeatherDataSource, String>,
        WeatherDataSourceRepositoryCustom {
}
