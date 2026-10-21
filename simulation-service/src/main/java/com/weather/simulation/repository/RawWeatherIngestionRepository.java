package com.weather.simulation.repository;

import com.weather.simulation.model.RawWeatherIngestion;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Đọc raw_weather_ingestions (service1 / service2 ghi). */
public interface RawWeatherIngestionRepository extends MongoRepository<RawWeatherIngestion, String>,
        RawWeatherIngestionRepositoryCustom {

    /** Nguồn đã có lượt thu thập nào chưa (chặn xóa nguồn đang dùng). */
    boolean existsBySourceCode(String sourceCode);
}
