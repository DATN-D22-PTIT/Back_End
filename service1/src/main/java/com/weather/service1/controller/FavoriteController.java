package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.request.CommuteWindowsRequest;
import com.weather.service1.dto.request.FavoritesRequest;
import com.weather.service1.dto.response.FavoritesResponse;
import com.weather.service1.service.FavoriteService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Địa điểm yêu thích và giờ đi làm của người dùng đăng nhập: X-User-Id do gateway gắn khi access token hợp lệ
 * (/api/v1/geo/** là đường dẫn public của gateway nên service tự kiểm tra; thiếu -> 401 error.unauthorized).
 */
@RestController
@RequestMapping(ApiPaths.GEO)
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    @GetMapping(ApiPaths.GEO_FAVORITES)
    public ApiResponse<FavoritesResponse> get(@RequestHeader(value = GeoController.HEADER_USER_ID, required = false) String userId) {
        return ApiResponse.ok(favoriteService.get(userId));
    }

    /** Thay danh sách tỉnh yêu thích (bỏ mã trùng, tối đa app.geo.max-favorites). */
    @PutMapping(ApiPaths.GEO_FAVORITES)
    public ApiResponse<FavoritesResponse> save(@Valid @RequestBody FavoritesRequest request,
                                               @RequestHeader(value = GeoController.HEADER_USER_ID, required = false) String userId) {
        return ApiResponse.ok(favoriteService.saveRegions(userId, request));
    }

    /** Thay khung giờ đi làm / tan làm (1 tới app.advisory.commute.max-windows khung, start < end). */
    @PutMapping(ApiPaths.GEO_FAVORITES_COMMUTE)
    public ApiResponse<FavoritesResponse> saveCommute(@Valid @RequestBody CommuteWindowsRequest request,
                                                      @RequestHeader(value = GeoController.HEADER_USER_ID, required = false) String userId) {
        return ApiResponse.ok(favoriteService.saveCommuteWindows(userId, request));
    }
}
