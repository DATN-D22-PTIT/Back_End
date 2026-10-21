package com.weather.simulation.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.simulation.constant.ApiPaths;
import com.weather.simulation.dto.request.DataSourceCreateRequest;
import com.weather.simulation.dto.request.DataSourceUpdateRequest;
import com.weather.simulation.dto.request.SourceStatusRequest;
import com.weather.simulation.dto.response.DataSourceResponse;
import com.weather.simulation.dto.response.SourceSyncResponse;
import com.weather.simulation.service.DataSourceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Nguồn dữ liệu (UC5.5): đọc cho RESEARCHER / ADMIN, ghi chỉ ADMIN (SecurityConfig). */
@RestController
@RequestMapping(ApiPaths.SOURCES)
@RequiredArgsConstructor
public class DataSourceController {

    private final DataSourceService dataSourceService;

    @GetMapping
    public ApiResponse<List<DataSourceResponse>> list() {
        return ApiResponse.ok(dataSourceService.list());
    }

    @GetMapping("/{code}")
    public ApiResponse<DataSourceResponse> get(@PathVariable String code) {
        return ApiResponse.ok(dataSourceService.get(code));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<DataSourceResponse> create(@Valid @RequestBody DataSourceCreateRequest request) {
        return ApiResponse.ok(dataSourceService.create(request));
    }

    @PutMapping("/{code}")
    public ApiResponse<DataSourceResponse> update(@PathVariable String code,
                                                  @Valid @RequestBody DataSourceUpdateRequest request) {
        return ApiResponse.ok(dataSourceService.update(code, request));
    }

    @PutMapping("/{code}/status")
    public ApiResponse<DataSourceResponse> updateStatus(@PathVariable String code,
                                                        @Valid @RequestBody SourceStatusRequest request) {
        return ApiResponse.ok(dataSourceService.updateStatus(code, request.status()));
    }

    /** Đồng bộ ngay qua job của service sở hữu (chuyển tiếp Authorization của ADMIN): 202 {sourceCode, started}. */
    @PostMapping("/{code}/sync")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<SourceSyncResponse> sync(@PathVariable String code,
                                                @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
                                                String authorization) {
        return ApiResponse.ok(dataSourceService.sync(code, authorization));
    }

    @DeleteMapping("/{code}")
    public ApiResponse<Void> delete(@PathVariable String code) {
        dataSourceService.delete(code);
        return ApiResponse.ok(null);
    }
}
