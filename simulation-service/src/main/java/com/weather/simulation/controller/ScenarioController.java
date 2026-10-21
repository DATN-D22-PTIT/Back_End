package com.weather.simulation.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.dto.request.RunRequest;
import com.weather.simulation.dto.request.ScenarioRequest;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.dto.response.ScenarioResponse;
import com.weather.simulation.dto.response.SessionResponse;
import com.weather.simulation.service.ScenarioService;
import com.weather.simulation.service.SimulationRunService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Kịch bản mô phỏng (UC3.1, UC3.6) và chạy kịch bản. */
@RestController
@RequestMapping(ApiPaths.SCENARIOS)
@RequiredArgsConstructor
public class ScenarioController {

    private final ScenarioService scenarioService;
    private final SimulationRunService runService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ScenarioResponse> create(@AuthenticationPrincipal JwtUserPrincipal user,
                                                @Valid @RequestBody ScenarioRequest request) {
        return ApiResponse.ok(scenarioService.create(user, request));
    }

    @GetMapping
    public ApiResponse<PageResponse<ScenarioResponse>> list(@AuthenticationPrincipal JwtUserPrincipal user,
                                                            @RequestParam(required = false) Integer page,
                                                            @RequestParam(required = false) Integer size,
                                                            @RequestParam(defaultValue = "false") boolean all) {
        return ApiResponse.ok(scenarioService.list(user, all, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<ScenarioResponse> get(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id) {
        return ApiResponse.ok(scenarioService.get(user, id));
    }

    @PutMapping("/{id}")
    public ApiResponse<ScenarioResponse> update(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id,
                                                @Valid @RequestBody ScenarioRequest request) {
        return ApiResponse.ok(scenarioService.update(user, id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id) {
        scenarioService.delete(user, id);
        return ApiResponse.ok(null);
    }

    /** Chạy kịch bản: 202 + phiên QUEUED (chạy nền); theo dõi tiến độ qua GET /simulation/sessions/{id}. */
    @PostMapping("/{id}/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<SessionResponse> run(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id,
                                            @Valid @RequestBody(required = false) RunRequest request) {
        return ApiResponse.ok(runService.run(user, id, request));
    }
}
