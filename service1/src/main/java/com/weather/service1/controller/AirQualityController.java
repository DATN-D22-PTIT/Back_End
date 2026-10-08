package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.response.AirQualityResponse;
import com.weather.service1.service.AirQualityService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Chất lượng không khí của tỉnh (public): AQI, mức, chất ô nhiễm chính hiện tại và theo giờ, nguồn Open-Meteo (CAMS).
 */
@RestController
@RequestMapping(ApiPaths.MAP_AIR_QUALITY)
@RequiredArgsConstructor
public class AirQualityController {

    private final AirQualityService airQualityService;

    /** hours: số giờ từ giờ hiện tại (mặc định app.air-quality.default-hours, tối đa app.air-quality.max-hours). */
    @GetMapping("/{regionCode}")
    public ApiResponse<AirQualityResponse> region(@PathVariable String regionCode,
                                                  @RequestParam(required = false) Integer hours) {
        return ApiResponse.ok(airQualityService.region(regionCode, hours));
    }
}
