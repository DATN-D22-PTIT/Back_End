package com.weather.service2.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service2.config.AppProperties;
import com.weather.service2.config.AsyncConfig;
import com.weather.service2.constant.ForecastJobs;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.dto.response.JobInfoResponse;
import com.weather.service2.dto.response.JobRunResponse;
import com.weather.service2.scheduler.JobLockManager;
import com.weather.service2.service.JobTriggerService;
import com.weather.service2.service.ObservationIngestionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Chạy thủ công job forecast-observation (nguồn OPEN_METEO_ARCHIVE) trên executor riêng (config/AsyncConfig). Khác lượt theo
 * lịch: không xét app.forecast.observation-enabled và trạng thái INACTIVE (quản trị viên chủ động yêu cầu), chỉ giới hạn tần
 * suất bằng khóa cooldown dùng chung giữa các instance.
 */
@Slf4j
@Service
public class JobTriggerServiceImpl implements JobTriggerService {

    private final ObservationIngestionService observation;
    private final JobLockManager locks;
    private final TaskExecutor executor;
    private final AppProperties props;

    public JobTriggerServiceImpl(ObservationIngestionService observation, JobLockManager locks,
                                 @Qualifier(AsyncConfig.JOB_EXECUTOR) TaskExecutor executor, AppProperties props) {
        this.observation = observation;
        this.locks = locks;
        this.executor = executor;
        this.props = props;
    }

    @Override
    public List<JobInfoResponse> list() {
        return List.of(new JobInfoResponse(ForecastSources.OPEN_METEO_ARCHIVE, ForecastJobs.OBSERVATION,
                props.getForecast().getObservationCron()));
    }

    @Override
    public JobRunResponse run(String sourceCode) {
        if (!ForecastSources.OPEN_METEO_ARCHIVE.equals(sourceCode)) {
            throw AppException.notFound("job.source.unknown", sourceCode);
        }
        String lockKey = ForecastJobs.OBSERVATION + ForecastJobs.MANUAL_SUFFIX;
        if (!locks.tryAcquire(lockKey, props.getJobs().getManualCooldown(), Instant.now())) {
            return new JobRunResponse(sourceCode, false);
        }
        try {
            executor.execute(this::runObservation);
        } catch (TaskRejectedException e) {
            log.warn("Hàng đợi job thủ công đầy, bỏ lượt {} (nguồn {})", ForecastJobs.OBSERVATION, sourceCode);
            return new JobRunResponse(sourceCode, false);
        }
        log.info("Đã xếp lượt chạy thủ công {} (nguồn {})", ForecastJobs.OBSERVATION, sourceCode);
        return new JobRunResponse(sourceCode, true);
    }

    private void runObservation() {
        try {
            observation.ingestRecent();
        } catch (RuntimeException e) {
            log.error("Lượt chạy thủ công {} thất bại", ForecastJobs.OBSERVATION, e);
        }
    }
}
