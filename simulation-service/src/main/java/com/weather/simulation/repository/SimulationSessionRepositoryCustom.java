package com.weather.simulation.repository;

import com.weather.simulation.model.EvaluationSummary;
import com.weather.simulation.model.SimulationSession;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Collection;

public interface SimulationSessionRepositoryCustom {

    /** Phiên theo điều kiện lọc (tham số null = không lọc), sắp createdAt giảm dần. */
    Page<SimulationSession> search(String runBy, String scenarioId, String status, Pageable pageable);

    /** QUEUED -> RUNNING (đặt startedAt, progress). false nếu phiên không còn ở QUEUED (đã xóa / đã hủy). */
    boolean markRunning(String id, int progress, Instant startedAt);

    /** Cập nhật tiến độ của phiên đang RUNNING. false nếu phiên không còn chạy. */
    boolean updateProgress(String id, int progress);

    /** RUNNING -> COMPLETED (progress 100, finishedAt). false nếu phiên không còn chạy. */
    boolean markCompleted(String id, Instant finishedAt);

    /** Phiên đang QUEUED / RUNNING -> FAILED kèm mã lỗi + chi tiết. false nếu phiên không còn chạy. */
    boolean markFailed(String id, String errorCode, String errorMessage, Instant finishedAt);

    /** Mọi phiên QUEUED / RUNNING tạo trước {@code createdBefore} -> FAILED. Trả số phiên đã đổi. */
    long failStale(Instant createdBefore, String errorCode, String errorMessage, Instant finishedAt);

    /** Đặt ghi chú. false nếu không còn phiên. */
    boolean updateNote(String id, String note);

    /** Lưu tóm tắt đánh giá. false nếu không còn phiên. */
    boolean saveEvaluation(String id, EvaluationSummary evaluation);

    /** Xóa các phiên theo id, trả số đã xóa. */
    long deleteByIds(Collection<String> ids);
}
