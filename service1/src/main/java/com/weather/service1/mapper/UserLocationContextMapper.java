package com.weather.service1.mapper;

import com.weather.service1.dto.request.MyLocationRequest;
import com.weather.service1.dto.response.ReverseGeocodeResponse;
import com.weather.service1.model.UserLocationContext;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Chuyển request vị trí người dùng + kết quả reverse geocode -> {@link UserLocationContext} (user_location_contexts). */
@Component
public class UserLocationContextMapper {

    /**
     * {@code userId} / {@code sessionId} đã chuẩn hóa (rỗng -> null); thiếu source -> {@link UserLocationContext#SOURCE_GPS}.
     * createdAt chỉ được ghi khi thêm mới (repository dùng $setOnInsert).
     */
    public UserLocationContext toModel(MyLocationRequest req, String userId, String sessionId, ReverseGeocodeResponse place,
                                       Instant now) {
        return UserLocationContext.builder()
                .userId(userId)
                .sessionId(sessionId)
                .regionCode(place.province() == null ? null : place.province().code())
                .communeCode(place.commune() == null ? null : place.commune().code())
                .displayName(place.displayName())
                .location(new GeoJsonPoint(req.lon(), req.lat()))
                .accuracyMeters(req.accuracy())
                .source(req.source() == null ? UserLocationContext.SOURCE_GPS : req.source())
                .createdAt(now)
                .updatedAt(now)
                .build();
    }
}
