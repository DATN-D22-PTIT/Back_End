package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.response.FloodListResponse;
import com.weather.service1.dto.response.FloodStationResponse;
import com.weather.service1.service.FloodService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Lũ sông (public): lưu lượng các trạm sông chính so với ngưỡng tương đối của trạm, nguồn Open-Meteo (GloFAS). */
@RestController
@RequestMapping(ApiPaths.MAP_FLOODS)
@RequiredArgsConstructor
public class FloodController {

    private final FloodService floodService;

    /** Mọi trạm: hôm nay, mức, đỉnh 7 ngày tới, ngưỡng. */
    @GetMapping
    public ApiResponse<FloodListResponse> stations() {
        return ApiResponse.ok(floodService.stations());
    }

    /** Lưu lượng theo ngày của một trạm (7 ngày qua + days ngày tới, mặc định 30). */
    @GetMapping("/{id}")
    public ApiResponse<FloodStationResponse> station(@PathVariable String id, @RequestParam(required = false) Integer days) {
        return ApiResponse.ok(floodService.station(id, days));
    }
}
