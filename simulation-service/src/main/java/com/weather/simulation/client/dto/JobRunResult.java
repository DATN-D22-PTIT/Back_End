package com.weather.simulation.client.dto;

/**
 * Kết quả POST /internal/jobs/{sourceCode}/run của service sở hữu nguồn: started = true nếu đã xếp lượt chạy, false nếu
 * một lượt chạy thủ công vừa được kích hoạt trong khoảng chờ (không xếp thêm).
 */
public record JobRunResult(String sourceCode, boolean started) {
}
