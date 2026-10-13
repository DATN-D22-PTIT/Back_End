package com.weather.service1.repository;

import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.NotificationPreference;
import com.weather.service1.model.UserPreference;

import java.time.Instant;
import java.util.List;

/**
 * Cập nhật từng trường của user_preferences (findAndModify, upsert theo _id = userId): chỉ $set trường của service1 và
 * updatedAt, không đụng tới các trường khác (tempUnit, language...). Trả bản ghi sau khi ghi, chỉ gồm watchedRegionCodes,
 * commuteWindows, notifications, defaultRegionCode, updatedAt.
 */
public interface UserPreferenceRepositoryCustom {

    /** $set watchedRegionCodes, updatedAt. */
    UserPreference setWatchedRegionCodes(String userId, List<String> regionCodes, Instant updatedAt);

    /** $set commuteWindows, updatedAt. */
    UserPreference setCommuteWindows(String userId, List<CommuteWindow> windows, Instant updatedAt);

    /** $set notifications (phần chung của cài đặt thông báo), defaultRegionCode (vị trí mặc định, null = bỏ chọn), updatedAt. */
    UserPreference setNotifications(String userId, NotificationPreference notifications, String defaultRegionCode, Instant updatedAt);
}
