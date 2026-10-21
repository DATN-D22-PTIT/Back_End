package com.weather.simulation.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.dto.response.AvailabilityResponse;
import com.weather.simulation.dto.response.BaselineRegionResponse;
import com.weather.simulation.dto.response.ClimateZoneResponse;
import com.weather.simulation.dto.response.SimulationLimitsResponse;
import com.weather.simulation.dto.response.SimulationParamResponse;
import com.weather.simulation.service.BaselineService;
import com.weather.simulation.service.SimulationCatalogService;
import com.weather.simulation.service.SimulationRunService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** Danh mục mô phỏng (tham số, giới hạn, vùng khí hậu), baseline và trạng thái sẵn sàng chạy (UC3.1, UC3.2). */
@RestController
@RequestMapping(ApiPaths.SIMULATION)
@RequiredArgsConstructor
public class SimulationController {

    private final SimulationCatalogService catalogService;
    private final BaselineService baselineService;
    private final SimulationRunService runService;

    @GetMapping("/params")
    public ApiResponse<List<SimulationParamResponse>> params() {
        return ApiResponse.ok(catalogService.params());
    }

    @GetMapping("/limits")
    public ApiResponse<SimulationLimitsResponse> limits() {
        return ApiResponse.ok(catalogService.limits());
    }

    @GetMapping("/zones")
    public ApiResponse<List<ClimateZoneResponse>> zones() {
        return ApiResponse.ok(catalogService.zones());
    }

    /** regionCodes=01,79&start=&lt;ISO-8601&gt;&hours=24. */
    @GetMapping("/baseline")
    public ApiResponse<List<BaselineRegionResponse>> baseline(@RequestParam(required = false) List<String> regionCodes,
                                                              @RequestParam(required = false) Instant start,
                                                              @RequestParam(required = false) Integer hours) {
        return ApiResponse.ok(baselineService.getBaseline(regionCodes, start, hours));
    }

    @GetMapping("/availability")
    public ApiResponse<AvailabilityResponse> availability(@RequestParam(required = false) String modelVersionId) {
        return ApiResponse.ok(runService.availability(modelVersionId));
    }
}
