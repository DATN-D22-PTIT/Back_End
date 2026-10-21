package com.weather.simulation.scheduler;

import com.weather.simulation.service.ExportService;
import com.weather.simulation.service.SessionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Việc định kỳ: phiên mô phỏng treo (QUEUED / RUNNING quá app.simulation.stale-after, vd. service khởi động lại giữa chừng)
 * -> FAILED; file xuất quá hạn giữ -> xóa, job EXPIRED (app.exports.cleanup-cron). Các thao tác idempotent, chạy nhiều
 * instance cùng lúc không sao.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MaintenanceScheduler {

    private final SessionService sessionService;
    private final ExportService exportService;

    @Scheduled(cron = "${app.simulation.stale-check-cron:0 */5 * * * *}")
    public void failStaleSessions() {
        try {
            long n = sessionService.failStaleSessions();
            if (n > 0) {
                log.info("Đánh dấu FAILED {} phiên mô phỏng treo", n);
            }
        } catch (RuntimeException e) {
            log.warn("Quét phiên mô phỏng treo lỗi: {}", e.getMessage());
        }
    }

    @Scheduled(cron = "${app.exports.cleanup-cron:0 0 * * * *}")
    public void cleanupExports() {
        try {
            exportService.cleanup();
        } catch (RuntimeException e) {
            log.warn("Dọn file xuất dữ liệu lỗi: {}", e.getMessage());
        }
    }
}
