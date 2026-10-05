package com.weather.service1.repository;

import com.weather.service1.model.UserPreference;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.Optional;

/** Truy cập user_preferences (_id = userId dạng chuỗi). */
public interface UserPreferenceRepository extends MongoRepository<UserPreference, String>, UserPreferenceRepositoryCustom {

    /** Địa điểm yêu thích và khung giờ đi làm của người dùng (chỉ đọc watchedRegionCodes, commuteWindows, updatedAt). */
    @Query(value = "{ '_id': ?0 }", fields = "{ 'watchedRegionCodes': 1, 'commuteWindows': 1, 'updatedAt': 1 }")
    Optional<UserPreference> findFavoritesById(String userId);
}
