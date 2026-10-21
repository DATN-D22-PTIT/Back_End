package com.weather.service2.dto.response;

/**
 * Kết quả yêu cầu chạy ngay các job của một nguồn (POST /internal/jobs/{sourceCode}/run).
 *
 * @param sourceCode mã nguồn
 * @param started    true = đã xếp lượt chạy bất đồng bộ; false = nguồn đã được chạy thủ công trong
 *                   app.jobs.manual-cooldown (trên bất kỳ instance nào) hoặc hàng đợi đầy, không xếp thêm
 */
public record JobRunResponse(String sourceCode, boolean started) {
}
