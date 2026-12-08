package com.weather.chatbot.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

/**
 * Thông tin thẻ xác nhận thao tác mô phỏng trả về cho frontend.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PendingActionResponse {

    private String actionType;
    private String status;
    private String scenarioName;
    private String targetType;
    private String regionCode;
    private String regionName;
    private Integer horizonHours;
    private String mode;
    private Map<String, Object> modifications;
    private String scenarioId;
    private String sessionId;
    private String errorMessage;
    private Instant resolvedAt;
}
