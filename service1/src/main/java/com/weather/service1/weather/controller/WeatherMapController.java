package com.weather.service1.weather.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.weather.service.WeatherQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Giá trị lớp thời tiết cho bản đồ (tô màu tỉnh / xã).
 */
@RestController
@RequestMapping("/api/v1/map/weather")
@RequiredArgsConstructor
public class WeatherMapController {

    private final WeatherQueryService queryService;

    /** layer = temp|cloud|wind|rain; level = province|commune (commune cần province). */
    @GetMapping
    public ApiResponse<WeatherQueryService.LayerValues> layer(@RequestParam String layer,
                                                              @RequestParam(required = false, defaultValue = "province") String level,
                                                              @RequestParam(required = false) String province) {
        return ApiResponse.ok(queryService.layer(layer, level, province));
    }

    /** Toàn bộ chỉ số hiện tại của 34 tỉnh. */
    @GetMapping("/all")
    public ApiResponse<WeatherQueryService.AllValues> all(@RequestParam(required = false, defaultValue = "province") String level) {
        return ApiResponse.ok(queryService.all(level));
    }
}
