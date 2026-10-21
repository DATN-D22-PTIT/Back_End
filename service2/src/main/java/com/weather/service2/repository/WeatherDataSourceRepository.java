package com.weather.service2.repository;

import com.weather.service2.model.WeatherDataSource;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập weather_data_sources (service2 chỉ cập nhật trạng thái nguồn OPEN_METEO_ARCHIVE). */
public interface WeatherDataSourceRepository extends MongoRepository<WeatherDataSource, String>,
        WeatherDataSourceRepositoryCustom {
}
