package com.weather.simulation.repository;

import com.weather.simulation.model.MeteorologicalZone;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập meteorological_zones (vùng khí hậu). */
public interface MeteorologicalZoneRepository extends MongoRepository<MeteorologicalZone, String> {
}
