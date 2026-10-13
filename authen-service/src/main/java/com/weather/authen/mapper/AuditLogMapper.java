package com.weather.authen.mapper;

import com.weather.authen.dto.response.AuditLogResponse;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.AuditLog;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Chuyển đổi sự kiện -> AuditLog (audit_logs) và AuditLog -> AuditLogResponse. Chỉ chuyển đổi dữ liệu, không truy cập DB:
 * service tra sẵn họ tên người thực hiện, IP, User-Agent rồi truyền vào.
 */
@Component
public class AuditLogMapper {

    /**
     * @param userName  họ tên người thực hiện (đã tra nếu sự kiện chưa có)
     * @param ipAddress IP của client (X-Forwarded-For của gateway nếu có), null nếu không có request
     * @param userAgent User-Agent đã cắt theo giới hạn, null nếu không có request
     */
    public AuditLog toNewLog(AuditEvent event, String userName, String ipAddress, String userAgent, Instant now) {
        return AuditLog.builder()
                .userId(event.userId())
                .userName(userName)
                .action(event.action())
                .targetEntity(event.targetEntity())
                .targetId(event.targetId())
                .targetName(event.targetName())
                .result(event.result())
                .errorCode(event.errorCode())
                .before(event.before())
                .after(event.after())
                .ipAddress(ipAddress)
                .userAgent(userAgent)
                .createdAt(now)
                .build();
    }

    public AuditLogResponse toResponse(AuditLog log) {
        return new AuditLogResponse(
                log.getId(),
                log.getUserId(),
                log.getUserName(),
                log.getAction() != null ? log.getAction().name() : null,
                log.getTargetEntity(),
                log.getTargetId(),
                log.getTargetName(),
                log.getResult() != null ? log.getResult().name() : null,
                log.getErrorCode(),
                log.getBefore(),
                log.getAfter(),
                log.getIpAddress(),
                log.getUserAgent(),
                log.getCreatedAt());
    }
}
