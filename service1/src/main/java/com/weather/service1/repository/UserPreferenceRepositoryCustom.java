package com.weather.service1.repository;

import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.NotificationPreference;
import com.weather.service1.model.UserPreference;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Cập nhật từng trường của user_preferences (findAndModify, upsert theo _id = userId): chỉ $set trường được yêu cầu và
 * updatedAt, không đụng tới các trường khác. Các hàm địa điểm yêu thích / thông báo trả bản ghi sau khi ghi gồm
 * watchedRegionCodes, commuteWindows, notifications, defaultRegionCode, updatedAt; {@link #setPersonal} trả các trường tùy
 * chọn cá nhân.
 */
public interface UserPreferenceRepositoryCustom {

    /** $set watchedRegionCodes, updatedAt. */
    UserPreference setWatchedRegionCodes(String userId, List<String> regionCodes, Instant updatedAt);

    /** $set commuteWindows, updatedAt. */
    UserPreference setCommuteWindows(String userId, List<CommuteWindow> windows, Instant updatedAt);

    /** $set notifications (phần chung của cài đặt thông báo), defaultRegionCode (vị trí mặc định, null = bỏ chọn), updatedAt. */
    UserPreference setNotifications(String userId, NotificationPreference notifications, String defaultRegionCode, Instant updatedAt);

    /**
     * $set các trường tùy chọn cá nhân trong {@code fields} (tên trường -> giá trị, chỉ defaultRegionCode / tempUnit / windUnit /
     * language / themeMode) và updatedAt. Trả bản ghi sau khi ghi gồm defaultRegionCode, tempUnit, windUnit, language,
     * themeMode, updatedAt.
     */
    UserPreference setPersonal(String userId, Map<String, String> fields, Instant updatedAt);
}
