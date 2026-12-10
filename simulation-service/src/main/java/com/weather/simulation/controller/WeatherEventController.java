package com.weather.simulation.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.dto.request.EventRunRequest;
import com.weather.simulation.dto.response.EventCatalogResponse;
import com.weather.simulation.dto.response.SessionResponse;
import com.weather.simulation.service.WeatherEventService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Mô phỏng trên các đợt thời tiết có thật. */
@RestController
@RequestMapping(ApiPaths.EVENTS)
@RequiredArgsConstructor
public class WeatherEventController {

    private final WeatherEventService eventService;

    @GetMapping
    public ApiResponse<EventCatalogResponse> list() {
        return ApiResponse.ok(eventService.list());
    }

    /** Chạy một đợt: 202 + phiên QUEUED (chạy nền); theo dõi qua GET /simulation/sessions/{id}. */
    @PostMapping("/{eventId}/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<SessionResponse> run(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String eventId,
                                            @Valid @RequestBody EventRunRequest request) {
        return ApiResponse.ok(eventService.run(user, eventId, request));
    }
}
