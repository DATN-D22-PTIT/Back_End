package com.weather.authen.dto.response;

import java.time.Instant;
import java.util.Map;

/**
 * Một dòng nhật ký. {@code action}: LOGIN, LOGOUT, REGISTER, PASSWORD_CHANGE, ROLE_CHANGE, USER_LOCK, USER_UNLOCK,
 * USER_CREATE, PROFILE_UPDATE; {@code result}: SUCCESS / FAILURE; {@code errorCode}: khóa lỗi khi thất bại.
 */
public record AuditLogResponse(
        String id,
        String userId,
        String userName,
        String action,
        String targetEntity,
        String targetId,
        String targetName,
        String result,
        String errorCode,
        Map<String, Object> before,
        Map<String, Object> after,
        String ipAddress,
        String userAgent,
        Instant createdAt
) {
}
