package com.weather.service1.repository;

import com.weather.service1.model.UserLocationContext;
import org.springframework.data.mongodb.repository.MongoRepository;

/** Truy cập user_location_contexts. */
public interface UserLocationContextRepository extends MongoRepository<UserLocationContext, String>,
        UserLocationContextRepositoryCustom {
}
