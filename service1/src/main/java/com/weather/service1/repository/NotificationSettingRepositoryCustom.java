package com.weather.service1.repository;

import com.weather.service1.model.NotificationChannel;
import com.weather.service1.model.NotificationType;

import java.time.Instant;
import java.util.Map;

/** Ghi notification_settings. */
public interface NotificationSettingRepositoryCustom {

    /**
     * Một lượt bulk upsert các dòng cài đặt chung (regionCode null) của người dùng trên kênh {@code channel}: mỗi loại một dòng,
     * $set enabled + updatedAt.
     */
    void upsertGeneral(String userId, NotificationChannel channel, Map<NotificationType, Boolean> enabledByType, Instant updatedAt);
}
