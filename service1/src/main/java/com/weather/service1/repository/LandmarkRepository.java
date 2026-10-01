package com.weather.service1.repository;

import com.weather.service1.model.Landmark;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập landmarks. */
public interface LandmarkRepository extends MongoRepository<Landmark, String>, LandmarkRepositoryCustom {
}
