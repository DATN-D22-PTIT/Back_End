package com.weather.authen.repository;

import com.weather.authen.model.AuditLog;
import org.springframework.data.mongodb.repository.MongoRepository;

/**
 * Nhật ký chỉ chèn mới ({@code insert}); tìm kiếm có lọc / phân trang ở fragment {@link AuditLogRepositoryCustom}.
 */
public interface AuditLogRepository extends MongoRepository<AuditLog, String>, AuditLogRepositoryCustom {
}
