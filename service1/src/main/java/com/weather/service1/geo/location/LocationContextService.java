package com.weather.service1.geo.location;

import com.mongodb.client.model.UpdateOptions;
import com.weather.service1.boundary.GeoSeeder;
import com.weather.service1.geo.reverse.ReverseGeocodeService;
import com.weather.service1.geo.reverse.ReverseGeocodeService.ReverseResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Service;

import java.util.Date;
import java.util.List;

/**
 * Lưu vị trí gần nhất của người dùng (user_location_contexts): mỗi userId (đã đăng nhập) hoặc sessionId (khách)
 * giữ một bản ghi, TTL 30 ngày theo updatedAt.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LocationContextService {

    private final ReverseGeocodeService reverse;
    private final MongoTemplate mongo;

    public ReverseResult save(MyLocationRequest req, String userId, String sessionId) {
        ReverseResult result = reverse.reverse(req.lat(), req.lon());
        String uid = blankToNull(userId);
        String sid = blankToNull(sessionId);
        Document filter = uid != null ? new Document("userId", uid) : new Document("userId", null).append("sessionId", sid);
        Date now = new Date();
        Document set = new Document("userId", uid)
                .append("sessionId", sid)
                .append("regionCode", result.province() == null ? null : result.province().code())
                .append("communeCode", result.commune() == null ? null : result.commune().code())
                .append("displayName", result.displayName())
                .append("location", new Document("type", "Point").append("coordinates", List.of(req.lon(), req.lat())))
                .append("accuracyMeters", req.accuracy())
                .append("source", req.source() == null ? "GPS" : req.source())
                .append("updatedAt", now);
        mongo.getCollection(GeoSeeder.LOCATION_CONTEXTS).updateOne(filter,
                new Document("$set", set).append("$setOnInsert", new Document("createdAt", now)),
                new UpdateOptions().upsert(true));
        return result;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
