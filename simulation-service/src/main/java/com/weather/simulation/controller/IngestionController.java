package com.weather.simulation.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.dto.response.IngestionResponse;
import com.weather.simulation.dto.response.IngestionSummaryResponse;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.service.IngestionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;

/** Dữ liệu thu thập (UC5.1 / UC5.2). */
@RestController
@RequestMapping(ApiPaths.INGESTIONS)
@RequiredArgsConstructor
public class IngestionController {

    private final IngestionService ingestionService;

    @GetMapping
    public ApiResponse<PageResponse<IngestionResponse>> list(@RequestParam(required = false) Instant from,
                                                             @RequestParam(required = false) Instant to,
                                                             @RequestParam(required = false) String regionCode,
                                                             @RequestParam(required = false) String sourceCode,
                                                             @RequestParam(required = false) String status,
                                                             @RequestParam(required = false) String dataType,
                                                             @RequestParam(required = false) Integer page,
                                                             @RequestParam(required = false) Integer size) {
        return ApiResponse.ok(ingestionService.list(from, to, regionCode, sourceCode, status, dataType, page, size));
    }

    @GetMapping("/summary")
    public ApiResponse<IngestionSummaryResponse> summary(@RequestParam(required = false) Instant from,
                                                         @RequestParam(required = false) Instant to) {
        return ApiResponse.ok(ingestionService.summary(from, to));
    }
}
