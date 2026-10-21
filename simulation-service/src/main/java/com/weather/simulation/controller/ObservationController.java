package com.weather.simulation.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.dto.response.ObservationResponse;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.service.ObservationService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** Tra cứu quan trắc (UC5.2). */
@RestController
@RequestMapping(ApiPaths.OBSERVATIONS)
@RequiredArgsConstructor
public class ObservationController {

    private final ObservationService observationService;

    @GetMapping
    public ApiResponse<PageResponse<ObservationResponse>> list(@RequestParam(required = false) String regionCode,
                                                               @RequestParam(required = false) Instant from,
                                                               @RequestParam(required = false) Instant to,
                                                               @RequestParam(required = false) String granularity,
                                                               @RequestParam(required = false) String sort,
                                                               @RequestParam(required = false) Integer page,
                                                               @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(observationService.list(regionCode, from, to, granularity, sort, page, size));
    }
}
