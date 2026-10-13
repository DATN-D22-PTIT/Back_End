package com.weather.service1.repository;

import com.weather.service1.model.NotificationEvent;

import java.util.Collection;
import java.util.List;

/** Ghi notification_events theo khóa chống trùng dedupeKey. */
public interface NotificationEventRepositoryCustom {

    /**
     * Một lượt bulk upsert theo dedupeKey: sự kiện chưa có thì thêm ($setOnInsert mọi trường), đã có thì giữ nguyên nội dung, chỉ
     * kéo dài expiresAt ($max). Trả các sự kiện của những dedupeKey đó sau khi ghi (chỉ _id, type, dedupeKey, createdAt,
     * expiresAt).
     */
    List<NotificationEvent> upsertByDedupeKey(Collection<NotificationEvent> events);
}
