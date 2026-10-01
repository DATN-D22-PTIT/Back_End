package com.weather.service1.repository;

import com.weather.service1.model.WeatherLayerConfig;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập weather_layer_configs. */
public interface WeatherLayerConfigRepository extends MongoRepository<WeatherLayerConfig, String>,
        WeatherLayerConfigRepositoryCustom {
}
