package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Vị trí gần nhất của người dùng (collection user_location_contexts): mỗi userId (đã đăng nhập) hoặc sessionId (khách,
 * userId = null) giữ một bản ghi. userId là chuỗi thường (không chuyển sang ObjectId).
 * <p>Index (config/MongoIndexInitializer): geo_location_ctx (2dsphere), ix_location_user, ix_location_session (sparse),
 * ttl_location_ctx (30 ngày theo updatedAt).
 */
@Document(collection = MongoCollections.USER_LOCATION_CONTEXTS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserLocationContext {

    /** Nguồn vị trí mặc định khi request không gửi source. */
    public static final String SOURCE_GPS = "GPS";

    /** ObjectId do MongoDB sinh khi upsert. */
    @Id
    private String id;

    private String userId;

    private String sessionId;

    private String regionCode;

    private String communeCode;

    private String displayName;

    private GeoJsonPoint location;

    private Double accuracyMeters;

    /** GPS | MANUAL | IP. */
    private String source;

    private Instant createdAt;

    private Instant updatedAt;
}
