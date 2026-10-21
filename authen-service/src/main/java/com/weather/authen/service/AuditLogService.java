package com.weather.authen.service;

import com.weather.authen.dto.response.AuditLogResponse;
import com.weather.authen.dto.response.PageResponse;
import com.weather.authen.model.AuditAction;
import com.weather.authen.model.AuditEvent;
import com.weather.authen.model.AuditResult;

/**
 * Nhật ký thao tác (audit_logs): ghi khi đăng nhập / đăng xuất / đăng ký / đổi mật khẩu / quản trị người dùng, tra cứu
 * cho trang quản trị và lịch sử hoạt động của chính người dùng.
 */
public interface AuditLogService {

    /**
     * Ghi một sự kiện, bổ sung IP (X-Forwarded-For của gateway nếu có), User-Agent của request hiện tại, thời điểm và
     * họ tên người thực hiện (nếu sự kiện chưa có). Lỗi khi ghi chỉ được ghi log, không bao giờ ném ra ngoài để không
     * làm hỏng nghiệp vụ đang chạy.
     */
    void record(AuditEvent event);

    /**
     * Tìm nhật ký, mới nhất trước. {@code from} / {@code to}: ISO-8601 (2026-10-09T08:00:00Z, có offset, giờ địa phương
     * không offset) hoặc ngày (2026-10-09: from = đầu ngày, to = cuối ngày) theo giờ Việt Nam; sai định dạng → 400
     * admin.date.invalid, from sau to → 400 admin.date.range. {@code page} nhỏ hơn 0 → 0; {@code size} null → mặc định,
     * ngoài [1, max] → kẹp về khoảng đó.
     */
    PageResponse<AuditLogResponse> search(AuditAction action, AuditResult result, String userId, String q,
                                          String from, String to, int page, Integer size);

    /**
     * Nhật ký của chính người dùng {@code userId} (người thực hiện = userId, UC6.6), dùng chung bộ lọc với
     * {@link #search}: action, from / to, page / size cùng quy tắc; userId rỗng → 401 error.unauthorized.
     */
    PageResponse<AuditLogResponse> searchOwn(String userId, AuditAction action, String from, String to, int page,
                                             Integer size);
}
