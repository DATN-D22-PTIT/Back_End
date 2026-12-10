package com.weather.simulation.service;

import com.weather.simulation.dto.response.SevereColdResponse;
import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.dto.response.PageResponse;
import com.weather.simulation.dto.response.RegionResultResponse;
import com.weather.simulation.dto.response.RegionSeriesResponse;
import com.weather.simulation.dto.response.SessionResponse;

import java.time.Instant;
import java.util.List;

/**
 * Phiên mô phỏng đã lưu (UC3.4) và kết quả (UC3.3). Người chạy hoặc ADMIN mới truy cập được (khác -> 401 error.forbidden, không có -> 404
 * simulation.session.notFound).
 */
public interface SessionService {

    /** Phiên của người gọi (all = true: của mọi người, chỉ ADMIN), lọc theo kịch bản / trạng thái, mới tạo trước. */
    PageResponse<SessionResponse> list(JwtUserPrincipal user, String scenarioId, String status, boolean all, Integer page,
                                       Integer size);

    SessionResponse get(JwtUserPrincipal user, String id);

    /** Đặt ghi chú (rỗng = xóa). */
    SessionResponse updateNote(JwtUserPrincipal user, String id, String note);

    /** Xóa phiên cùng kết quả và đánh giá. */
    void delete(JwtUserPrincipal user, String id);

    /** Các giờ có kết quả, tăng dần (rỗng nếu phiên chưa xong). */
    List<Instant> timeline(JwtUserPrincipal user, String id);

    /** Kết quả mọi tỉnh tại một giờ (time null = giờ đầu tiên của timeline). */
    List<RegionResultResponse> resultsAt(JwtUserPrincipal user, String id, Instant time);

    /** Chuỗi kết quả theo giờ của một tỉnh; tỉnh không thuộc phiên -> 404 simulation.result.notFound. */
    RegionSeriesResponse regionSeries(JwtUserPrincipal user, String id, String regionCode);

    /**
     * Các tỉnh rét hại theo ngày (trung bình ngày dưới 13 °C, QĐ 18/2021) ở số liệu nền và ở kịch bản; chỉ các ngày giờ Việt
     * Nam có đủ 24 giờ kết quả.
     */
    SevereColdResponse severeCold(JwtUserPrincipal user, String id);

    /** Phiên QUEUED / RUNNING quá app.simulation.stale-after -> FAILED (scheduler). Trả số phiên đã đổi. */
    long failStaleSessions();
}
