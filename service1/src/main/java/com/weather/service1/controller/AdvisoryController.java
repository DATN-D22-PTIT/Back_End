package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.response.AdvisoryListResponse;
import com.weather.service1.dto.response.RegionAdvisoryResponse;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.util.CurrentUserUtils;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cảnh báo / gợi ý 48 giờ tới từ dự báo theo giờ (public). Người dùng trong access token (nếu có, token tùy chọn) chỉ dùng
 * để lấy khung giờ đi làm đã lưu của người dùng.
 */
@RestController
@RequestMapping(ApiPaths.MAP_ADVISORIES)
@RequiredArgsConstructor
public class AdvisoryController {

    private final AdvisoryService advisoryService;

    /** Cảnh báo đang hiệu lực của 34 tỉnh (level giảm dần rồi from). */
    @GetMapping
    public ApiResponse<AdvisoryListResponse> all() {
        return ApiResponse.ok(advisoryService.all());
    }

    /** Cảnh báo của một tỉnh + mưa giờ đi làm; commute = "HH:mm-HH:mm[,HH:mm-HH:mm...]" (không có: khung của người dùng / mặc định). */
    @GetMapping("/{regionCode}")
    public ApiResponse<RegionAdvisoryResponse> region(@PathVariable String regionCode,
                                                      @RequestParam(required = false) String commute,
                                                      @AuthenticationPrincipal JwtUserPrincipal user) {
        return ApiResponse.ok(advisoryService.region(regionCode, commute, CurrentUserUtils.userId(user)));
    }
}
