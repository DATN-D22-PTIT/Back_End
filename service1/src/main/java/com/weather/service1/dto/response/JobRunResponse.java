package com.weather.service1.dto.response;

/**
 * Kết quả yêu cầu chạy ngay các job của một nguồn (POST /internal/jobs/{sourceCode}/run): started = true khi đã xếp lượt chạy
 * nền; false khi nguồn này vừa được chạy tay trong app.jobs.manual-cooldown (không xếp thêm lượt).
 */
public record JobRunResponse(String sourceCode, boolean started) {
}
