package com.weather.service2.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service2.constant.ApiPaths;
import com.weather.service2.dto.request.RecentLocationRequest;
import com.weather.service2.dto.response.LocationDetailResponse;
import com.weather.service2.dto.response.LocationRef;
import com.weather.service2.dto.response.RecentLocationItem;
import com.weather.service2.dto.response.ResolveLocationResponse;
import com.weather.service2.service.LocationService;
import com.weather.security.jwt.JwtUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** UC2.1 xác định vị trí + UC2.2 tìm kiếm/lịch sử địa điểm. */
@RestController
@RequestMapping(ApiPaths.LOCATIONS)
@RequiredArgsConstructor
public class LocationController {

    private final LocationService locationService;

    /** Tùy chọn đăng nhập: có user + vị trí mặc định -> trả; ngược lại 204 để FE xin quyền GPS. */
    @GetMapping("/current")
    public ResponseEntity<ApiResponse<ResolveLocationResponse>> current(
            @AuthenticationPrincipal JwtUserPrincipal user) {
        return locationService.current(user == null ? null : user.userId())
                .map(r -> ResponseEntity.ok(ApiResponse.ok(r)))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @GetMapping("/resolve")
    public ApiResponse<ResolveLocationResponse> resolve(@RequestParam double lat, @RequestParam double lon) {
        return ApiResponse.ok(locationService.resolve(lat, lon));
    }

    @GetMapping("/search")
    public ApiResponse<List<LocationRef>> search(@RequestParam String q,
                                                 @RequestParam(required = false) Integer limit) {
        return ApiResponse.ok(locationService.search(q, limit));
    }

    @GetMapping("/recent")
    public ApiResponse<List<RecentLocationItem>> recent(@AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(locationService.recent(user.userId()));
    }

    @PostMapping("/recent")
    public ApiResponse<Void> addRecent(@AuthenticationPrincipal JwtUserPrincipal user,
                                       @Valid @RequestBody RecentLocationRequest request) {
        locationService.addRecent(user.userId(), request);
        return ApiResponse.ok(null);
    }

    @DeleteMapping("/recent/{locationId}")
    public ApiResponse<Void> deleteRecent(@AuthenticationPrincipal JwtUserPrincipal user,
                                          @PathVariable String locationId) {
        locationService.deleteRecent(user.userId(), locationId);
        return ApiResponse.ok(null);
    }

    @GetMapping("/{id}")
    public ApiResponse<LocationDetailResponse> detail(@PathVariable String id) {
        return ApiResponse.ok(locationService.detail(id));
    }
}
