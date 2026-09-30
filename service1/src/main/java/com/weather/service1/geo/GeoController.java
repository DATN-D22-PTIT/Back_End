package com.weather.service1.geo;

import com.weather.commons.dto.ApiResponse;
import com.weather.commons.exception.AppException;
import com.weather.service1.geo.location.LocationContextService;
import com.weather.service1.geo.location.MyLocationRequest;
import com.weather.service1.geo.reverse.ReverseGeocodeService;
import com.weather.service1.geo.search.SearchService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Tìm kiếm địa điểm, reverse geocode và lưu vị trí người dùng.
 * X-User-Id do gateway gắn khi request có access token hợp lệ (đường dẫn public vẫn cho khách dùng).
 */
@RestController
@RequestMapping("/api/v1/geo")
@RequiredArgsConstructor
public class GeoController {

    public static final String HEADER_USER_ID = "X-User-Id";
    public static final String HEADER_SESSION_ID = "X-Session-Id";

    private final SearchService searchService;
    private final ReverseGeocodeService reverseService;
    private final LocationContextService locationService;

    /**
     * Gợi ý khi gõ (tối thiểu 2 ký tự): nội bộ trước, rồi Photon.
     * source=local: chỉ kết quả nội bộ (trả ngay, dùng để hiện gợi ý trước khi Photon trả lời).
     */
    @GetMapping("/search/suggest")
    public ApiResponse<SearchService.SearchResult> suggest(@RequestParam(required = false) String q,
                                                           @RequestParam(required = false, defaultValue = "8") Integer limit,
                                                           @RequestParam(required = false) Double lat,
                                                           @RequestParam(required = false) Double lon,
                                                           @RequestParam(required = false, defaultValue = "all") String source) {
        boolean localOnly = "local".equalsIgnoreCase(source);
        if (!localOnly && !"all".equalsIgnoreCase(source)) {
            throw AppException.badRequest("source chỉ nhận all hoặc local");
        }
        return ApiResponse.ok(searchService.suggest(q, limit, lat, lon, localOnly));
    }

    /** Tìm đầy đủ (khi nhấn Enter): nội bộ + Nominatim. */
    @GetMapping("/search")
    public ApiResponse<SearchService.SearchResult> search(@RequestParam(required = false) String q,
                                                          @RequestParam(required = false, defaultValue = "10") Integer limit) {
        return ApiResponse.ok(searchService.search(q, limit));
    }

    @GetMapping("/reverse")
    public ApiResponse<ReverseGeocodeService.ReverseResult> reverse(@RequestParam Double lat, @RequestParam Double lon) {
        return ApiResponse.ok(reverseService.reverse(lat, lon));
    }

    /** Lưu vị trí hiện tại (user đăng nhập theo X-User-Id, khách theo X-Session-Id; thiếu thì cấp mới qua header phản hồi). */
    @PostMapping("/my-location")
    public ApiResponse<ReverseGeocodeService.ReverseResult> myLocation(@Valid @RequestBody MyLocationRequest request,
                                                                       @RequestHeader(value = HEADER_USER_ID, required = false) String userId,
                                                                       @RequestHeader(value = HEADER_SESSION_ID, required = false) String sessionId,
                                                                       HttpServletResponse response) {
        String sid = sessionId;
        if (sid != null && (sid.length() > 100 || !sid.matches("[A-Za-z0-9._:-]*"))) {
            throw AppException.badRequest("X-Session-Id không hợp lệ");
        }
        if ((userId == null || userId.isBlank()) && (sid == null || sid.isBlank())) {
            sid = UUID.randomUUID().toString();
        }
        if (sid != null && !sid.isBlank()) {
            response.setHeader(HEADER_SESSION_ID, sid.trim());
        }
        return ApiResponse.ok("Đã lưu vị trí", locationService.save(request, userId, sid));
    }
}
