package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.request.PreferencesRequest;
import com.weather.service1.dto.response.PreferencesResponse;
import com.weather.service1.service.PreferenceService;
import com.weather.service1.util.CurrentUserUtils;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tùy chọn cá nhân của người dùng đăng nhập (UC6.4): vị trí mặc định, đơn vị đo, ngôn ngữ, giao diện. Bắt buộc access token
 * (gateway và config/SecurityConfig): thiếu / sai token -> 401 error.unauthorized, hết hạn -> 403 auth.token.expired.
 */
@RestController
@RequestMapping(ApiPaths.PREFERENCES)
@RequiredArgsConstructor
public class PreferenceController {

    private final PreferenceService preferenceService;

    @GetMapping
    public ApiResponse<PreferencesResponse> get(@AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(preferenceService.get(CurrentUserUtils.userId(user)));
    }

    /** Cập nhật từng phần: trường null / không gửi giữ nguyên. */
    @PutMapping
    public ApiResponse<PreferencesResponse> update(@AuthenticationPrincipal JwtUserPrincipal user,
                                                   @RequestBody PreferencesRequest request) {
        return ApiResponse.ok(preferenceService.update(CurrentUserUtils.userId(user), request));
    }
}
