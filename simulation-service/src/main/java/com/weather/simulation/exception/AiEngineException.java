package com.weather.simulation.exception;

import lombok.Getter;

/** Lỗi khi gọi ai-engine: không kết nối được, chưa nạp model, từ chối request, hoặc phản hồi không hợp lệ. */
@Getter
public class AiEngineException extends RuntimeException {

    /** Loại lỗi để service chọn trạng thái / thông báo phù hợp. */
    public enum Kind {
        /** Không kết nối được / hết thời gian chờ. */
        UNREACHABLE,
        /** Engine trả 503 model.unavailable (không có model phù hợp đã nạp). */
        MODEL_UNAVAILABLE,
        /** Engine từ chối request (4xx). */
        REJECTED,
        /** Engine lỗi nội bộ (5xx khác) hoặc phản hồi không đọc được. */
        ENGINE_ERROR
    }

    private final Kind kind;

    public AiEngineException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }
}
