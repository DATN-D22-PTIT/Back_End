package com.weather.service1.service;

import com.weather.service1.dto.response.JobInfoResponse;
import com.weather.service1.dto.response.JobRunResponse;

import java.util.List;

/**
 * Job đồng bộ chạy tay (endpoint nội bộ /internal/jobs, chỉ ADMIN, simulation-service gọi khi quản trị viên bấm "Đồng bộ ngay").
 * service1 sở hữu các nguồn OPEN_METEO (thời tiết tỉnh + dự báo lưới), OPEN_METEO_MARINE (dự báo biển), OPEN_METEO_FLOOD (lưu
 * lượng sông + ngưỡng), GDACS (bão).
 */
public interface JobTriggerService {

    /** Mọi job đồng bộ của service1 (mỗi job một dòng, cron lấy từ cấu hình app.*). */
    List<JobInfoResponse> list();

    /**
     * Chạy nền ngay các job của nguồn {@code sourceCode} (theo thứ tự trong {@link #list()}; job dữ liệu nguy hiểm xong thì đánh
     * giá lại cảnh báo + sinh thông báo như lịch định kỳ). Mỗi nguồn chỉ một lượt chạy tay trong app.jobs.manual-cooldown trên
     * mọi instance (khóa job_locks): đã có lượt -> started = false. Chạy được cả khi nguồn INACTIVE (thao tác chủ động của quản
     * trị viên; trạng thái INACTIVE được giữ). Nguồn không thuộc service1 -> 404 job.source.unknown; hàng đợi executor đầy
     * -> 503 job.busy.
     */
    JobRunResponse run(String sourceCode);
}
