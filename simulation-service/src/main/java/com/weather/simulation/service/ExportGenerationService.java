package com.weather.simulation.service;

/**
 * Sinh file .xlsx của một yêu cầu xuất (chạy nền, thread pool app.exports.executor): PENDING -> RUNNING -> COMPLETED (đường
 * dẫn, số dòng, hạn giữ file) hoặc FAILED.
 */
public interface ExportGenerationService {

    /**
     * Xếp yêu cầu vào hàng đợi sinh file (trả về ngay).
     *
     * @throws org.springframework.core.task.TaskRejectedException khi hàng đợi đầy
     */
    void generate(String jobId);
}
