package com.weather.service2.scheduler;

import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ForecastJobs;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.service.ObservationIngestionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Job định kỳ ghi quan trắc vào observed_weather_history (tiền đề UC2.5). Nhiều instance dùng chung khóa job_locks
 * nên mỗi lượt chỉ chạy ở một instance. Mặc định mỗi 6 giờ (app.forecast.observation-cron, observation-slot = chu kỳ cron).
 * Tắt bằng app.forecast.observation-enabled=false, hoặc tạm dừng bằng cách đặt nguồn OPEN_METEO_ARCHIVE thành INACTIVE trong
 * weather_data_sources (trang Dữ liệu & AI): khi đó lượt theo lịch bị bỏ qua (không giành khóa, không ghi gì).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ObservationScheduler {

    private final ObservationIngestionService ingestion;
    private final JobLockManager locks;
    private final AppProperties props;

    @Scheduled(cron = "${app.forecast.observation-cron:0 20 */6 * * *}",
            zone = "${app.forecast.timezone:Asia/Ho_Chi_Minh}")
    public void observe() {
        if (!props.getForecast().isObservationEnabled()) {
            return;
        }
        if (ingestion.isSourceInactive()) {
            log.info("Nguồn {} đang INACTIVE, bỏ qua lượt {}", ForecastSources.OPEN_METEO_ARCHIVE, ForecastJobs.OBSERVATION);
            return;
        }
        if (!locks.tryAcquire(ForecastJobs.OBSERVATION, props.getForecast().getObservationSlot(), Instant.now())) {
            return;
        }
        try {
            ingestion.ingestRecent();
        } catch (RuntimeException e) {
            log.error("Job quan trắc thất bại", e);
        }
    }
}
