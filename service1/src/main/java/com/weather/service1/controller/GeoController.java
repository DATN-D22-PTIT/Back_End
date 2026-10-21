package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.commons.i18n.Messages;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.constant.UserHeaders;
import com.weather.service1.dto.request.MyLocationRequest;
import com.weather.service1.dto.response.ReverseGeocodeResponse;
import com.weather.service1.dto.response.SearchResponse;
import com.weather.service1.service.LocationContextService;
import com.weather.service1.service.ReverseGeocodeService;
import com.weather.service1.service.SearchService;
import com.weather.service1.util.CurrentUserUtils;
import com.weather.security.jwt.JwtUserPrincipal;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tìm kiếm địa điểm, reverse geocode và lưu vị trí người dùng.
 * Người dùng lấy từ access token khi request có token hợp lệ (token tùy chọn: đường dẫn public vẫn cho khách dùng).
 */
@RestController
@RequestMapping(ApiPaths.GEO)
@RequiredArgsConstructor
public class GeoController {

    public static final String HEADER_SESSION_ID = UserHeaders.SESSION_ID;

    private final SearchService searchService;
    private final ReverseGeocodeService reverseService;
    private final LocationContextService locationService;
    private final Messages messages;

    /**
     * Gợi ý khi gõ (tối thiểu app.geo.min-query-length ký tự): nội bộ trước, rồi Photon.
     * source=local: chỉ kết quả nội bộ (trả ngay, dùng để hiện gợi ý trước khi Photon trả lời).
     */
    @GetMapping("/search/suggest")
    public ApiResponse<SearchResponse> suggest(@RequestParam(required = false) String q,
                                               @RequestParam(required = false) Integer limit,
                                               @RequestParam(required = false) Double lat,
                                               @RequestParam(required = false) Double lon,
                                               @RequestParam(required = false) String source) {
        return ApiResponse.ok(searchService.suggest(q, limit, lat, lon, source));
    }

    /** Tìm đầy đủ (khi nhấn Enter): nội bộ + Nominatim. */
    @GetMapping("/search")
    public ApiResponse<SearchResponse> search(@RequestParam(required = false) String q,
                                              @RequestParam(required = false) Integer limit) {
        return ApiResponse.ok(searchService.search(q, limit));
    }

    @GetMapping("/reverse")
    public ApiResponse<ReverseGeocodeResponse> reverse(@RequestParam Double lat, @RequestParam Double lon) {
        return ApiResponse.ok(reverseService.reverse(lat, lon));
    }

    /** Lưu vị trí hiện tại (user đăng nhập theo access token, khách theo X-Session-Id; thiếu thì cấp mới qua header phản hồi). */
    @PostMapping("/my-location")
    public ApiResponse<ReverseGeocodeResponse> myLocation(@Valid @RequestBody MyLocationRequest request,
                                                          @AuthenticationPrincipal JwtUserPrincipal user,
                                                          @RequestHeader(value = HEADER_SESSION_ID, required = false) String sessionId,
                                                          HttpServletResponse response) {
        String userId = CurrentUserUtils.userId(user);
        String sid = locationService.resolveSessionId(userId, sessionId);
        if (sid != null) {
            response.setHeader(HEADER_SESSION_ID, sid);
        }
        return ApiResponse.ok("geo.location.saved", messages.get("geo.location.saved"), locationService.save(request, userId, sid));
    }
}
