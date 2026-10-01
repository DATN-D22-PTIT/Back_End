package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.response.AllValuesResponse;
import com.weather.service1.dto.response.LayerValuesResponse;
import com.weather.service1.service.WeatherQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Giá trị lớp thời tiết cho bản đồ (tô màu tỉnh / xã).
 */
@RestController
@RequestMapping(ApiPaths.MAP_WEATHER)
@RequiredArgsConstructor
public class WeatherMapController {

    private final WeatherQueryService queryService;

    /** layer = temp|cloud|wind|rain (hoặc lớp đang bật trong DB); level = province (mặc định) | commune (commune cần province). */
    @GetMapping
    public ApiResponse<LayerValuesResponse> layer(@RequestParam String layer,
                                                  @RequestParam(required = false) String level,
                                                  @RequestParam(required = false) String province) {
        return ApiResponse.ok(queryService.layer(layer, level, province));
    }

    /** Toàn bộ chỉ số hiện tại của 34 tỉnh (level mặc định province). */
    @GetMapping("/all")
    public ApiResponse<AllValuesResponse> all(@RequestParam(required = false) String level) {
        return ApiResponse.ok(queryService.all(level));
    }
}
