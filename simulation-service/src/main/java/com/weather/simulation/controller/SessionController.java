package com.weather.simulation.controller;

import com.weather.simulation.dto.response.SevereColdResponse;
import com.weather.commons.dto.ApiResponse;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.dto.request.SessionNoteRequest;
import com.weather.simulation.dto.response.EvaluationResponse;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.dto.response.RegionResultResponse;
import com.weather.simulation.dto.response.RegionSeriesResponse;
import com.weather.simulation.dto.response.SessionResponse;
import com.weather.simulation.service.EvaluationService;
import com.weather.simulation.service.SessionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

/** Phiên mô phỏng đã lưu (UC3.4), kết quả (UC3.3), đánh giá với thực tế (UC3.5). */
@RestController
@RequestMapping(ApiPaths.SESSIONS)
@RequiredArgsConstructor
public class SessionController {

    private final SessionService sessionService;
    private final EvaluationService evaluationService;

    @GetMapping
    public ApiResponse<PageResponse<SessionResponse>> list(@AuthenticationPrincipal JwtUserPrincipal user,
                                                           @RequestParam(required = false) String scenarioId,
                                                           @RequestParam(required = false) String status,
                                                           @RequestParam(required = false) Integer page,
                                                           @RequestParam(required = false) Integer size,
                                                           @RequestParam(defaultValue = "false") boolean all) {
        return ApiResponse.ok(sessionService.list(user, scenarioId, status, all, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<SessionResponse> get(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id) {
        return ApiResponse.ok(sessionService.get(user, id));
    }

    @PutMapping("/{id}/note")
    public ApiResponse<SessionResponse> updateNote(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id,
                                                   @Valid @RequestBody SessionNoteRequest request) {
        return ApiResponse.ok(sessionService.updateNote(user, id, request.note()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id) {
        sessionService.delete(user, id);
        return ApiResponse.ok(null);
    }

    @GetMapping("/{id}/timeline")
    public ApiResponse<List<Instant>> timeline(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id) {
        return ApiResponse.ok(sessionService.timeline(user, id));
    }

    /** Kết quả mọi tỉnh tại một giờ (time ISO-8601; bỏ trống = giờ đầu tiên). */
    @GetMapping("/{id}/results")
    public ApiResponse<List<RegionResultResponse>> resultsAt(@AuthenticationPrincipal JwtUserPrincipal user,
                                                             @PathVariable String id,
                                                             @RequestParam(required = false) Instant time) {
        return ApiResponse.ok(sessionService.resultsAt(user, id, time));
    }

    @GetMapping("/{id}/results/{regionCode}")
    public ApiResponse<RegionSeriesResponse> regionSeries(@AuthenticationPrincipal JwtUserPrincipal user,
                                                          @PathVariable String id, @PathVariable String regionCode) {
        return ApiResponse.ok(sessionService.regionSeries(user, id, regionCode));
    }

    /** Các tỉnh rét hại theo ngày ở số liệu nền và ở kịch bản. */
    @GetMapping("/{id}/severe-cold")
    public ApiResponse<SevereColdResponse> severeCold(@AuthenticationPrincipal JwtUserPrincipal user,
                                                      @PathVariable String id) {
        return ApiResponse.ok(sessionService.severeCold(user, id));
    }

    @PostMapping("/{id}/evaluation")
    public ApiResponse<EvaluationResponse> evaluate(@AuthenticationPrincipal JwtUserPrincipal user, @PathVariable String id) {
        return ApiResponse.ok(evaluationService.evaluate(user, id));
    }

    @GetMapping("/{id}/evaluation")
    public ApiResponse<EvaluationResponse> evaluation(@AuthenticationPrincipal JwtUserPrincipal user,
                                                      @PathVariable String id) {
        return ApiResponse.ok(evaluationService.get(user, id));
    }
}
