package com.weather.service1.service;

import com.weather.service1.dto.request.MyLocationRequest;
import com.weather.service1.dto.response.ReverseGeocodeResponse;

/**
 * Lưu vị trí gần nhất của người dùng (user_location_contexts): mỗi userId (đã đăng nhập) hoặc sessionId (khách)
 * giữ một bản ghi, TTL 30 ngày theo updatedAt.
 */
public interface LocationContextService {

    /**
     * Mã phiên hiệu lực của request: sessionId dài hơn app.geo.session-id-max-length hoặc có ký tự ngoài [A-Za-z0-9._:-]
     * -> 400 geo.sessionId.invalid; khách chưa có phiên (không userId, không sessionId) -> cấp UUID mới.
     * Trả mã phiên đã bỏ khoảng trắng, hoặc null khi không có phiên (người dùng đăng nhập không gửi sessionId).
     */
    String resolveSessionId(String userId, String sessionId);

    /** Reverse geocode vị trí rồi upsert bản ghi của user (ưu tiên userId) hoặc phiên khách; trả kết quả reverse. */
    ReverseGeocodeResponse save(MyLocationRequest req, String userId, String sessionId);
}
