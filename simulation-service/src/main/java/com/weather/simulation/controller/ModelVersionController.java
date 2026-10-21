package com.weather.simulation.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.dto.request.ModelRequest;
import com.weather.simulation.dto.request.ModelStatusRequest;
import com.weather.simulation.dto.response.EngineStatusResponse;
import com.weather.simulation.dto.response.ModelVersionResponse;
import com.weather.simulation.service.ModelVersionService;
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

import java.util.List;

/** Phiên bản model AI (UC5.4): đọc cho RESEARCHER / ADMIN, ghi chỉ ADMIN (SecurityConfig). */
@RestController
@RequestMapping(ApiPaths.MODELS)
@RequiredArgsConstructor
public class ModelVersionController {

    private final ModelVersionService modelVersionService;

    @GetMapping
    public ApiResponse<List<ModelVersionResponse>> list(@RequestParam(required = false) String purpose,
                                                        @RequestParam(required = false) String status) {
        return ApiResponse.ok(modelVersionService.list(purpose, status));
    }

    /** Trạng thái ai-engine và các model đang nạp. */
    @GetMapping("/engine")
    public ApiResponse<EngineStatusResponse> engine() {
        return ApiResponse.ok(modelVersionService.engineStatus());
    }

    @GetMapping("/{id}")
    public ApiResponse<ModelVersionResponse> get(@PathVariable String id) {
        return ApiResponse.ok(modelVersionService.get(id));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ModelVersionResponse> create(@AuthenticationPrincipal JwtUserPrincipal user,
                                                    @Valid @RequestBody ModelRequest request) {
        return ApiResponse.ok(modelVersionService.create(user, request));
    }

    @PutMapping("/{id}")
    public ApiResponse<ModelVersionResponse> update(@PathVariable String id, @Valid @RequestBody ModelRequest request) {
        return ApiResponse.ok(modelVersionService.update(id, request));
    }

    @PutMapping("/{id}/status")
    public ApiResponse<ModelVersionResponse> updateStatus(@PathVariable String id,
                                                          @Valid @RequestBody ModelStatusRequest request) {
        return ApiResponse.ok(modelVersionService.updateStatus(id, request.status()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable String id) {
        modelVersionService.delete(id);
        return ApiResponse.ok(null);
    }
}
