package com.weather.service1.dto.response;

/**
 * Một job đồng bộ của service (GET /internal/jobs): mã nguồn dữ liệu (weather_data_sources._id), tên job (khóa job_locks), biểu
 * thức cron (giờ Việt Nam). Một nguồn có thể có nhiều job.
 */
public record JobInfoResponse(String sourceCode, String jobName, String cron) {
}
