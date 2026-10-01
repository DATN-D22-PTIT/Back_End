package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.config.AppProperties;
import com.weather.service1.dto.request.MyLocationRequest;
import com.weather.service1.dto.response.ReverseGeocodeResponse;
import com.weather.service1.mapper.UserLocationContextMapper;
import com.weather.service1.repository.UserLocationContextRepository;
import com.weather.service1.service.LocationContextService;
import com.weather.service1.service.ReverseGeocodeService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Lưu vị trí gần nhất của người dùng (user_location_contexts): mỗi userId (đã đăng nhập) hoặc sessionId (khách)
 * giữ một bản ghi, TTL 30 ngày theo updatedAt.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LocationContextServiceImpl implements LocationContextService {

    /** Ký tự được phép trong X-Session-Id. */
    private static final Pattern SESSION_ID = Pattern.compile("[A-Za-z0-9._:-]*");

    private final ReverseGeocodeService reverse;
    private final UserLocationContextRepository locationContextRepository;
    private final UserLocationContextMapper locationContextMapper;
    private final AppProperties props;

    @Override
    public String resolveSessionId(String userId, String sessionId) {
        String sid = sessionId;
        if (sid != null && (sid.length() > props.getGeo().getSessionIdMaxLength() || !SESSION_ID.matcher(sid).matches())) {
            throw AppException.badRequest("geo.sessionId.invalid");
        }
        if (blankToNull(userId) == null && blankToNull(sid) == null) {
            sid = UUID.randomUUID().toString();
        }
        return blankToNull(sid);
    }

    @Override
    public ReverseGeocodeResponse save(MyLocationRequest req, String userId, String sessionId) {
        ReverseGeocodeResponse result = reverse.reverse(req.lat(), req.lon());
        locationContextRepository.upsertLatest(locationContextMapper.toModel(req, blankToNull(userId), blankToNull(sessionId),
                result, Instant.now()));
        return result;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
