package com.weather.service1.repository;

import com.weather.service1.model.UserPreference;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;

import java.util.List;
import java.util.Optional;

/** Truy cập user_preferences (_id = userId dạng chuỗi). */
public interface UserPreferenceRepository extends MongoRepository<UserPreference, String>, UserPreferenceRepositoryCustom {

    /** Địa điểm yêu thích và khung giờ đi làm của người dùng (chỉ đọc watchedRegionCodes, commuteWindows, updatedAt). */
    @Query(value = "{ '_id': ?0 }", fields = "{ 'watchedRegionCodes': 1, 'commuteWindows': 1, 'updatedAt': 1 }")
    Optional<UserPreference> findFavoritesById(String userId);

    /** Tùy chọn cá nhân UC6.4 (chỉ đọc defaultRegionCode, tempUnit, windUnit, language, themeMode, updatedAt). */
    @Query(value = "{ '_id': ?0 }",
            fields = "{ 'defaultRegionCode': 1, 'tempUnit': 1, 'windUnit': 1, 'language': 1, 'themeMode': 1, 'updatedAt': 1 }")
    Optional<UserPreference> findPersonalById(String userId);

    /** Cài đặt thông báo: phần chung và vị trí mặc định (chỉ đọc notifications, defaultRegionCode). */
    @Query(value = "{ '_id': ?0 }", fields = "{ 'notifications': 1, 'defaultRegionCode': 1 }")
    Optional<UserPreference> findNotificationsById(String userId);

    /**
     * Mọi người dùng có bản ghi tùy chọn, chỉ các trường để sinh thông báo: vị trí mặc định, tỉnh yêu thích, khung giờ đi làm,
     * cài đặt thông báo.
     */
    @Query(value = "{}", fields = "{ 'defaultRegionCode': 1, 'watchedRegionCodes': 1, 'commuteWindows': 1, 'notifications': 1 }")
    List<UserPreference> findNotificationTargets();
}
