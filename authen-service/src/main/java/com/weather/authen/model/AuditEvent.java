package com.weather.authen.model;

import com.weather.authen.constant.AuditKeys;
import lombok.Builder;

import java.util.Map;

/**
 * Một sự kiện cần ghi nhật ký (không phải @Document): service dựng rồi giao cho AuditLogService, nơi bổ sung IP,
 * User-Agent, thời điểm và ghi vào audit_logs.
 *
 * @param userName để null thì AuditLogService tự tra họ tên theo {@code userId}
 */
@Builder
public record AuditEvent(String userId, String userName, AuditAction action, String targetEntity, String targetId,
                         String targetName, AuditResult result, String errorCode,
                         Map<String, Object> before, Map<String, Object> after) {

    /** Builder do Lombok sinh, thêm các bước điền sẵn người thực hiện / đối tượng từ User. */
    public static class AuditEventBuilder {

        /** Người thực hiện là {@code user}; null thì giữ nguyên (chưa xác định được tài khoản). */
        public AuditEventBuilder actor(User user) {
            if (user != null) {
                this.userId = user.getId();
                this.userName = user.getFullName();
            }
            return this;
        }

        /** Đối tượng bị tác động là tài khoản {@code user}. */
        public AuditEventBuilder targetUser(User user) {
            this.targetEntity = AuditKeys.TARGET_USER;
            this.targetId = user.getId();
            this.targetName = user.getFullName();
            return this;
        }

        public AuditEventBuilder success() {
            this.result = AuditResult.SUCCESS;
            return this;
        }

        /** Thất bại với mã lỗi (khóa i18n). */
        public AuditEventBuilder failure(String errorCode) {
            this.result = AuditResult.FAILURE;
            this.errorCode = errorCode;
            return this;
        }
    }
}
