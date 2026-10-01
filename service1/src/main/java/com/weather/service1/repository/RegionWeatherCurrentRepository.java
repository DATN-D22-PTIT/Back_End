package com.weather.service1.repository;

import com.weather.service1.model.RegionWeatherCurrent;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.Optional;

/** Truy cập region_weather_current. */
public interface RegionWeatherCurrentRepository extends MongoRepository<RegionWeatherCurrent, String>,
        RegionWeatherCurrentRepositoryCustom {

    /** updatedAt của bản ghi mới nhất (chỉ đọc trường updatedAt). */
    Optional<UpdatedAtView> findFirstByOrderByUpdatedAtDesc();

    /** Projection chỉ có updatedAt. */
    interface UpdatedAtView {
        Instant getUpdatedAt();
    }
}
