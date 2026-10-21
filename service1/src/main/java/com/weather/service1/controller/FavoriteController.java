package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.request.CommuteWindowsRequest;
import com.weather.service1.dto.request.FavoritesRequest;
import com.weather.service1.dto.response.FavoritesResponse;
import com.weather.service1.service.FavoriteService;
import com.weather.service1.util.CurrentUserUtils;
import com.weather.security.jwt.JwtUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Địa điểm yêu thích và giờ đi làm của người dùng đăng nhập: userId lấy từ access token (/api/v1/geo/** là đường dẫn public
 * của gateway nên service tự kiểm tra, xem config/SecurityConfig; thiếu / sai token -> 401 error.unauthorized, hết hạn -> 403
 * auth.token.expired).
 */
@RestController
@RequestMapping(ApiPaths.GEO)
@RequiredArgsConstructor
public class FavoriteController {

    private final FavoriteService favoriteService;

    @GetMapping(ApiPaths.GEO_FAVORITES)
    public ApiResponse<FavoritesResponse> get(@AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(favoriteService.get(CurrentUserUtils.userId(user)));
    }

    /** Thay danh sách tỉnh yêu thích (bỏ mã trùng, tối đa app.geo.max-favorites). */
    @PutMapping(ApiPaths.GEO_FAVORITES)
    public ApiResponse<FavoritesResponse> save(@Valid @RequestBody FavoritesRequest request,
                                               @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(favoriteService.saveRegions(CurrentUserUtils.userId(user), request));
    }

    /** Thay khung giờ đi làm / tan làm (1 tới app.advisory.commute.max-windows khung, start < end). */
    @PutMapping(ApiPaths.GEO_FAVORITES_COMMUTE)
    public ApiResponse<FavoritesResponse> saveCommute(@Valid @RequestBody CommuteWindowsRequest request,
                                                      @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(favoriteService.saveCommuteWindows(CurrentUserUtils.userId(user), request));
    }
}
