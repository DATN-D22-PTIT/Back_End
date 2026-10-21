package com.weather.service2.model;

import com.weather.service2.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.bson.types.ObjectId;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Lịch sử địa điểm xem gần đây của user, collection user_search_histories (TTL 180 ngày theo searchedAt).
 * Một (user, regionCode) chỉ giữ một bản ghi (service upsert, cập nhật searchedAt).
 */
@Document(collection = MongoCollections.USER_SEARCH_HISTORIES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserSearchHistory {

    @Id
    private ObjectId id;

    private String userId;

    /**
     * Từ khóa người dùng gõ khi tìm (UC2.2); chọn địa điểm không qua tìm kiếm thì là tên địa điểm (validator yêu cầu không
     * rỗng). Tách khỏi địa điểm đã chọn (regionCode, placeName).
     */
    private String query;

    /** Địa điểm đã chọn (mã tỉnh / xã). */
    private String regionCode;

    /** Tên đầy đủ của địa điểm đã chọn lúc ghi. */
    private String placeName;

    private GeoJsonPoint location;

    private Instant searchedAt;
}
