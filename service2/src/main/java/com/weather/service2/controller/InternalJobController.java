package com.weather.service2.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service2.constant.ApiPaths;
import com.weather.service2.dto.response.JobInfoResponse;
import com.weather.service2.dto.response.JobRunResponse;
import com.weather.service2.service.JobTriggerService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Job đồng bộ nội bộ (chỉ ADMIN, gọi service-to-service; api-gateway không định tuyến /internal/**): danh sách job theo nguồn
 * và chạy ngay các job của một nguồn (202, chạy bất đồng bộ).
 */
@RestController
@RequestMapping(ApiPaths.INTERNAL_JOBS)
@RequiredArgsConstructor
public class InternalJobController {

    private final JobTriggerService jobTriggerService;

    @GetMapping
    public ApiResponse<List<JobInfoResponse>> list() {
        return ApiResponse.ok(jobTriggerService.list());
    }

    @PostMapping(ApiPaths.INTERNAL_JOB_RUN)
    public ResponseEntity<ApiResponse<JobRunResponse>> run(@PathVariable String sourceCode) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.ok(jobTriggerService.run(sourceCode)));
    }
}
