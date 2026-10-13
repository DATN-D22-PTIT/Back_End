package com.weather.authen.repository;

import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditLog;
import com.weather.authen.model.AuditResult;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;

/** Tìm nhật ký cho trang quản trị, mới nhất trước. */
public interface AuditLogRepositoryCustom {

    /**
     * Lọc theo hành động, kết quả, người thực hiện, khoảng thời gian [from, to] (trường null = không lọc);
     * {@code q} khớp một phần họ tên người thực hiện / tên đối tượng (không phân biệt hoa thường / dấu tiếng Việt),
     * đầu IP, hoặc đúng id đối tượng. Sắp createdAt giảm dần.
     */
    Page<AuditLog> search(AuditLogFilter filter, Pageable pageable);

    /** Điều kiện lọc nhật ký. */
    record AuditLogFilter(AuditAction action, AuditResult result, String userId, String q, Instant from, Instant to) {
    }
}
