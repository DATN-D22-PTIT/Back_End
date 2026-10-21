package com.weather.service2.repository;

import com.weather.service2.model.UserSearchHistory;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;

import java.time.Instant;
import java.util.List;

public interface UserSearchHistoryRepositoryCustom {

    /**
     * Upsert theo (userId, regionCode): có rồi thì cập nhật searchedAt + placeName + location (và query nếu có), chưa có thì
     * thêm. {@code query} = từ khóa người dùng gõ; null thì giữ query đã lưu, bản ghi mới lấy placeName làm query.
     */
    void upsertRecent(String userId, String regionCode, String query, String placeName,
                      GeoJsonPoint location, Instant searchedAt);

    /** Danh sách gần đây, mới nhất trước. */
    List<UserSearchHistory> findRecent(String userId, int limit);

    /** Xóa 1 mục lịch sử; trả về false nếu không có. */
    boolean deleteRecent(String userId, String regionCode);

    /** Giữ tối đa max mục/user, xóa các mục cũ nhất vượt quá. */
    void trim(String userId, int max);
}
