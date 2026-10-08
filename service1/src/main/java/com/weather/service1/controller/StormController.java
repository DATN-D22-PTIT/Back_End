package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.response.StormListResponse;
import com.weather.service1.dto.response.StormResponse;
import com.weather.service1.service.StormService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Bão / áp thấp nhiệt đới khu vực Biển Đông và lân cận (public), nguồn GDACS (EC-JRC/UN). */
@RestController
@RequestMapping(ApiPaths.MAP_STORMS)
@RequiredArgsConstructor
public class StormController {

    private final StormService stormService;

    /** Bão còn hoạt động hoặc tan trong days ngày qua (mặc định 7). */
    @GetMapping
    public ApiResponse<StormListResponse> list(@RequestParam(required = false) Integer days) {
        return ApiResponse.ok(stormService.list(days));
    }

    /** Một cơn bão (id = eventid của GDACS). */
    @GetMapping("/{id}")
    public ApiResponse<StormResponse> storm(@PathVariable String id) {
        return ApiResponse.ok(stormService.storm(id));
    }
}
