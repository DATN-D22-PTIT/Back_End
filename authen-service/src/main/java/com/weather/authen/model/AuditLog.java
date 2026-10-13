package com.weather.authen.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

/**
 * Nhật ký thao tác (collection weather_auth_db.audit_logs), cùng cấu trúc audit_logs của weather_db.
 * Chỉ chèn mới, không sửa. TTL index ttl_audit_created xóa bản ghi sau app.audit.retention.
 */
@Document(collection = "audit_logs")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditLog {

    @Id
    private String id;

    /** Người thực hiện (users._id dạng chuỗi); null khi đăng nhập thất bại mà không xác định được tài khoản. */
    private String userId;

    /** Họ tên người thực hiện lúc ghi; không xác định được tài khoản thì là email / SĐT đã nhập. */
    private String userName;

    private AuditAction action;

    /** Loại đối tượng bị tác động (vd. USER), null nếu không có. */
    private String targetEntity;

    private String targetId;

    /** Tên đối tượng lúc ghi (vd. họ tên tài khoản bị khóa) để hiển thị, không cần tra lại. */
    private String targetName;

    private AuditResult result;

    /** Mã lỗi (khóa i18n, vd. auth.credentials.invalid) khi result = FAILURE. */
    private String errorCode;

    /** Giá trị trước khi đổi (vd. { roles: [...] }). */
    private Map<String, Object> before;

    /** Giá trị sau khi đổi / chi tiết thêm (vd. { method: "PASSWORD" }). */
    private Map<String, Object> after;

    private String ipAddress;

    private String userAgent;

    private Instant createdAt;
}
