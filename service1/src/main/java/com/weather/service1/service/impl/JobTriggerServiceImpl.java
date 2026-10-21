package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.dto.response.JobInfoResponse;
import com.weather.service1.dto.response.JobRunResponse;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.scheduler.JobLockManager;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.service.FloodService;
import com.weather.service1.service.JobTriggerService;
import com.weather.service1.service.MarineService;
import com.weather.service1.service.NotificationDispatchService;
import com.weather.service1.service.StormService;
import com.weather.service1.service.WeatherIngestionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Danh mục job đồng bộ của service1 theo nguồn và chạy tay qua executor weatherTaskExecutor. Thứ tự / hành vi giống lịch
 * định kỳ (scheduler/WeatherScheduler): job dữ liệu nguy hiểm (biển, bão, lũ) chạy xong thì đánh giá lại cảnh báo và sinh thông
 * báo. Khóa chạy tay: job_locks "&lt;sourceCode&gt;:MANUAL" theo khung app.jobs.manual-cooldown.
 */
@Slf4j
@Service
public class JobTriggerServiceImpl implements JobTriggerService {

    private static final String MANUAL_LOCK_SUFFIX = ":MANUAL";

    private final AdvisoryService advisories;
    private final NotificationDispatchService notifications;
    private final AppProperties props;
    private final TaskExecutor executor;
    private final JobLockManager jobLockManager;
    private final List<SyncJob> jobs;

    public JobTriggerServiceImpl(WeatherIngestionService ingestion, MarineService marine, StormService storms,
                                 FloodService floods, AdvisoryService advisories, NotificationDispatchService notifications,
                                 AppProperties props, @Qualifier("weatherTaskExecutor") TaskExecutor executor,
                                 JobLockManager jobLockManager) {
        this.advisories = advisories;
        this.notifications = notifications;
        this.props = props;
        this.executor = executor;
        this.jobLockManager = jobLockManager;
        this.jobs = List.of(
                new SyncJob(WeatherDataSource.OPEN_METEO, WeatherJobs.PROVINCE_CURRENT,
                        () -> props.getWeather().getProvinceCron(), ingestion::runProvinceJob, false),
                new SyncJob(WeatherDataSource.OPEN_METEO, WeatherJobs.GRID_FORECAST,
                        () -> props.getWeather().getGridForecastCron(), ingestion::runGridForecastJob, false),
                new SyncJob(WeatherDataSource.OPEN_METEO_MARINE, WeatherJobs.MARINE_FORECAST,
                        () -> props.getMarine().getCron(), marine::runRefreshJob, true),
                new SyncJob(WeatherDataSource.OPEN_METEO_FLOOD, WeatherJobs.FLOOD_DISCHARGE,
                        () -> props.getFlood().getCron(), floods::runRefreshJob, true),
                new SyncJob(WeatherDataSource.OPEN_METEO_FLOOD, WeatherJobs.FLOOD_THRESHOLDS,
                        () -> props.getFlood().getThresholdCron(), floods::runThresholdJob, true),
                new SyncJob(WeatherDataSource.GDACS, WeatherJobs.STORM_TRACKS,
                        () -> props.getStorm().getCron(), storms::runRefreshJob, true));
    }

    @Override
    public List<JobInfoResponse> list() {
        return jobs.stream().map(j -> new JobInfoResponse(j.sourceCode(), j.jobName(), j.cron().get())).toList();
    }

    @Override
    public JobRunResponse run(String sourceCode) {
        String code = sourceCode == null ? "" : sourceCode.trim();
        List<SyncJob> selected = jobs.stream().filter(j -> j.sourceCode().equals(code)).toList();
        if (selected.isEmpty()) {
            throw AppException.notFound("job.source.unknown", code);
        }
        if (!jobLockManager.tryAcquire(code + MANUAL_LOCK_SUFFIX, props.getJobs().getManualCooldown(), Instant.now())) {
            log.info("Nguồn {} vừa được chạy tay trong {}, bỏ qua yêu cầu", code, props.getJobs().getManualCooldown());
            return new JobRunResponse(code, false);
        }
        try {
            executor.execute(() -> runAll(code, selected));
        } catch (TaskRejectedException e) {
            throw AppException.serviceUnavailable("job.busy");
        }
        log.info("Đã xếp lượt chạy tay nguồn {} ({} job)", code, selected.size());
        return new JobRunResponse(code, true);
    }

    /** Chạy lần lượt các job của nguồn; lỗi một job không chặn job sau (job tự ghi raw_weather_ingestions / trạng thái nguồn). */
    private void runAll(String sourceCode, List<SyncJob> selected) {
        boolean hazard = false;
        for (SyncJob job : selected) {
            try {
                int written = job.run().getAsInt();
                hazard |= job.refreshAdvisories() && written >= 0;
                log.info("Chạy tay {} / {}: {}", sourceCode, job.jobName(), written);
            } catch (RuntimeException e) {
                log.error("Chạy tay {} / {} lỗi", sourceCode, job.jobName(), e);
            }
        }
        if (hazard) {
            try {
                advisories.refresh();
                notifications.dispatchAdvisories();
            } catch (RuntimeException e) {
                log.warn("Không đánh giá lại được cảnh báo sau khi chạy tay {}: {}", sourceCode, e.getMessage());
            }
        }
    }

    /**
     * Một job đồng bộ: nguồn, tên job (khóa job_locks), cron (đọc từ cấu hình khi liệt kê), lệnh chạy (trả số bản ghi, âm khi
     * lỗi), có đánh giá lại cảnh báo sau khi chạy hay không.
     */
    private record SyncJob(String sourceCode, String jobName, Supplier<String> cron, IntSupplier run,
                           boolean refreshAdvisories) {
    }
}
