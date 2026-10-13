package com.weather.service1.repository;

import com.weather.service1.model.UserLocationContext;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;

/** Truy cập user_location_contexts. */
public interface UserLocationContextRepository extends MongoRepository<UserLocationContext, String>,
        UserLocationContextRepositoryCustom {

    /** Vị trí gần nhất của mọi người dùng đã đăng nhập (bỏ phiên khách; chỉ đọc userId, regionCode, updatedAt). */
    @Query(value = "{ 'userId': { '$ne': null } }", fields = "{ 'userId': 1, 'regionCode': 1, 'updatedAt': 1 }")
    List<UserLocationContext> findUserRegions();
}
