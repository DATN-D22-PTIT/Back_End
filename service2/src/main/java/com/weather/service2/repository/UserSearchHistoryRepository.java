package com.weather.service2.repository;

import com.weather.service2.model.UserSearchHistory;
import org.bson.types.ObjectId;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface UserSearchHistoryRepository extends MongoRepository<UserSearchHistory, ObjectId>,
        UserSearchHistoryRepositoryCustom {
}
