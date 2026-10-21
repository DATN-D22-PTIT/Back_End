package com.weather.simulation.service;

/**
 * Thực thi nền một phiên mô phỏng (thread pool app.simulation.executor): QUEUED -> RUNNING, dựng baseline, gọi ai-engine
 * POST /v1/simulate, ghi simulation_results (mỗi (tỉnh, giờ) một bản kèm baseline đã dùng) -> COMPLETED; lỗi -> FAILED kèm
 * mã lỗi + chi tiết.
 */
public interface SimulationExecutionService {

    /**
     * Xếp phiên vào hàng đợi chạy nền (trả về ngay).
     *
     * @throws org.springframework.core.task.TaskRejectedException khi hàng đợi đầy
     */
    void execute(String sessionId);
}
