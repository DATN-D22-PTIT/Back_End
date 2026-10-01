package com.weather.service1.repository;

import com.weather.service1.model.GridPoint;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập grid_points. */
public interface GridPointRepository extends MongoRepository<GridPoint, String>, GridPointRepositoryCustom {
}
