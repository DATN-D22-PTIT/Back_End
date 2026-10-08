package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.response.MarineListResponse;
import com.weather.service1.dto.response.MarinePointResponse;
import com.weather.service1.service.MarineService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Dự báo biển (public): điểm ngoài khơi của tỉnh ven biển và điểm biển / đảo (Hoàng Sa, Trường Sa...), nguồn Open-Meteo Marine. */
@RestController
@RequestMapping(ApiPaths.MAP_MARINE)
@RequiredArgsConstructor
public class MarineController {

    private final MarineService marineService;

    /** Giờ hiện tại của mọi điểm. */
    @GetMapping
    public ApiResponse<MarineListResponse> points() {
        return ApiResponse.ok(marineService.points());
    }

    /** Điểm ngoài khơi của tỉnh (province = mã tỉnh); tỉnh không giáp biển -> data null. */
    @GetMapping(ApiPaths.MAP_MARINE_NEAREST)
    public ApiResponse<MarinePointResponse> nearest(@RequestParam String province,
                                                    @RequestParam(required = false) Integer hours) {
        return ApiResponse.ok(marineService.nearest(province, hours).orElse(null));
    }

    /** Chuỗi theo giờ (hours mốc từ giờ hiện tại, mặc định 72) và theo ngày của một điểm. */
    @GetMapping("/{id}")
    public ApiResponse<MarinePointResponse> point(@PathVariable String id, @RequestParam(required = false) Integer hours) {
        return ApiResponse.ok(marineService.point(id, hours));
    }
}
