package com.weather.service1.controller;

import com.weather.commons.dto.ApiResponse;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.dto.response.JobInfoResponse;
import com.weather.service1.dto.response.JobRunResponse;
import com.weather.service1.service.JobTriggerService;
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
 * Job đồng bộ nội bộ (service-to-service, gateway KHÔNG định tuyến /internal/**): chỉ ADMIN theo access token
 * (config/SecurityConfig). simulation-service gọi qua Eureka khi quản trị viên bấm "Đồng bộ ngay" một nguồn dữ liệu.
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

    /** Xếp lượt chạy nền các job của nguồn; trả 202. */
    @PostMapping(ApiPaths.INTERNAL_JOB_RUN)
    public ResponseEntity<ApiResponse<JobRunResponse>> run(@PathVariable String sourceCode) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ApiResponse.ok(jobTriggerService.run(sourceCode)));
    }
}
