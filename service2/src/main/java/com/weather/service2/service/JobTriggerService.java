package com.weather.service2.service;

import com.weather.service2.dto.response.JobInfoResponse;
import com.weather.service2.dto.response.JobRunResponse;

import java.util.List;

/**
 * Job đồng bộ nội bộ của service2 (/internal/jobs, chỉ ADMIN; simulation-service gọi cho nút "Đồng bộ ngay" của trang Dữ
 * liệu và AI). service2 sở hữu nguồn OPEN_METEO_ARCHIVE (job forecast-observation).
 */
public interface JobTriggerService {

    /** Danh sách job theo nguồn mà service2 chạy được: mỗi job một mục (sourceCode, jobName, cron). */
    List<JobInfoResponse> list();

    /**
     * Xếp lượt chạy ngay (bất đồng bộ) mọi job của nguồn {@code sourceCode}. Mỗi nguồn chỉ chạy thủ công một lần trong
     * app.jobs.manual-cooldown trên mọi instance (khóa job_locks {@code <job>:MANUAL:<mốc>}): gọi lại trong khoảng đó trả
     * started = false và không xếp gì. Chạy được cả khi nguồn đang INACTIVE (trạng thái vẫn giữ INACTIVE). Nguồn không do
     * service2 đồng bộ -> 404 job.source.unknown.
     */
    JobRunResponse run(String sourceCode);
}
