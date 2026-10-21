package com.weather.simulation.repository;

import com.weather.simulation.model.ExportJob;

import java.time.Instant;
import java.util.List;

public interface ExportJobRepositoryCustom {

    /** PENDING -> RUNNING. false nếu job không còn PENDING. */
    boolean markRunning(String id, Instant startedAt);

    /** RUNNING -> COMPLETED với thông tin file. false nếu job không còn RUNNING. */
    boolean markCompleted(String id, String filePath, String fileName, long fileSize, long rowCount, boolean truncated,
                          Instant finishedAt, Instant expiresAt);

    /** PENDING / RUNNING -> FAILED. false nếu job không còn chạy. */
    boolean markFailed(String id, String errorCode, String errorMessage, Instant finishedAt);

    /** Job COMPLETED đã quá hạn giữ file (expiresAt ≤ now). */
    List<ExportJob> findExpired(Instant now);

    /** COMPLETED -> EXPIRED (bỏ đường dẫn file). */
    boolean markExpired(String id);

    /** Mọi job PENDING / RUNNING tạo trước {@code createdBefore} -> FAILED. Trả số job đã đổi. */
    long failStale(Instant createdBefore, String errorCode, String errorMessage, Instant finishedAt);
}
