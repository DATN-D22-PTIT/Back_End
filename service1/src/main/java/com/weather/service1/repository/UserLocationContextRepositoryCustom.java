package com.weather.service1.repository;

import com.weather.service1.model.UserLocationContext;

/** Upsert vị trí gần nhất trên user_location_contexts. */
public interface UserLocationContextRepositoryCustom {

    /**
     * Mỗi người dùng (theo userId) hoặc khách (userId = null, theo sessionId) giữ một bản ghi: $set toàn bộ thuộc tính
     * (kể cả null), $setOnInsert createdAt.
     */
    void upsertLatest(UserLocationContext context);
}
