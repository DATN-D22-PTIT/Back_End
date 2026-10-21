package com.weather.simulation.service;

import com.weather.security.jwt.JwtUserPrincipal;
import com.weather.simulation.dto.request.ExportRequest;
import com.weather.simulation.dto.response.ExportJobResponse;
import com.weather.simulation.dto.response.PageResponse;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Xuất dữ liệu ra Excel (UC5.3): tạo yêu cầu (sinh file nền), danh sách, tải file, dọn file hết hạn. Người yêu cầu hoặc ADMIN
 * mới xem / tải được.
 */
public interface ExportService {

    /** File đã sinh: đường dẫn trên đĩa, tên tải về, kích thước. */
    record ExportFile(Path path, String fileName, long size) {
    }

    /**
     * Kiểm tra bộ lọc, tạo export_jobs PENDING (tiêu đề cột theo {@code locale}) và sinh file nền. SIMULATION_RESULTS cần
     * sessionId của phiên COMPLETED mà người gọi truy cập được. Hàng đợi đầy -> 503 data.export.queueFull.
     */
    ExportJobResponse create(JwtUserPrincipal user, ExportRequest request, Locale locale);

    /** Yêu cầu của người gọi (all = true: của mọi người, chỉ ADMIN), mới tạo trước. */
    PageResponse<ExportJobResponse> list(JwtUserPrincipal user, boolean all, Integer page, Integer size);

    ExportJobResponse get(JwtUserPrincipal user, String id);

    /** File để tải; chưa COMPLETED -> 409 data.export.not_ready; file đã mất -> 404 data.export.fileMissing. */
    ExportFile download(JwtUserPrincipal user, String id);

    /** Xóa file quá hạn giữ (job -> EXPIRED) và đánh dấu FAILED các job treo. Trả số job đã đổi. */
    int cleanup();
}
