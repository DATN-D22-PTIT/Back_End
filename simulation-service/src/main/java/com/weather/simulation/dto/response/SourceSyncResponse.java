package com.weather.simulation.dto.response;

/**
 * Kết quả yêu cầu đồng bộ ngay: started = true nếu service sở hữu đã xếp lượt chạy (false: vừa có lượt chạy thủ công trong
 * khoảng chờ); service = serviceId sở hữu job.
 */
public record SourceSyncResponse(String sourceCode, boolean started, String service) {
}
