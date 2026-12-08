package com.weather.chatbot.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

/**
 * Thông số kịch bản mô phỏng được đề xuất và đang chờ người dùng xác nhận chạy.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PendingSimulationAction {

    /**
     * Loại thao tác (hiện tại: RUN_SIMULATION).
     */
    private String actionType;

    /**
     * Trạng thái: PENDING, CONFIRMED, CANCELLED, FAILED.
     */
    private String status;

    private String scenarioName;

    private String targetType;

    private String regionCode;

    private String regionName;

    private Integer horizonHours;

    /** Cách áp điều chỉnh của kịch bản: SHOCK (áp một lần, mặc định) | SUSTAINED (duy trì suốt thời gian mô phỏng). */
    private String mode;

    /**
     * Các điều chỉnh tham số (khóa theo /api/v1/simulation/params, ví dụ temperatureDelta, humidityDelta...).
     */
    private Map<String, Object> modifications;

    /**
     * ID kịch bản đã tạo sau khi người dùng xác nhận.
     */
    private String scenarioId;

    /**
     * ID phiên mô phỏng đã chạy sau khi người dùng xác nhận.
     */
    private String sessionId;

    private String errorMessage;

    private Instant resolvedAt;
}
