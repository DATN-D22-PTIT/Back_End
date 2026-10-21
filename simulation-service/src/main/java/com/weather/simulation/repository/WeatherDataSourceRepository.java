package com.weather.simulation.repository;

import com.weather.simulation.model.WeatherDataSource;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập weather_data_sources (chỉ $set từng trường, không ghi đè cả document - service1 / service2 cùng cập nhật). */
public interface WeatherDataSourceRepository extends MongoRepository<WeatherDataSource, String>,
        WeatherDataSourceRepositoryCustom {
}
