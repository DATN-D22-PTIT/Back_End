package com.weather.service2.scheduler;

import com.weather.service2.component.ForecastRefreshTracker;
import com.weather.service2.config.AppProperties;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Định kỳ (app.forecast.ingestion-flush-interval, mặc định 15 phút) ghi một bản raw_weather_ingestions tổng hợp các lượt nạp
 * dự báo trong cửa sổ vừa qua (component/ForecastRefreshTracker); cửa sổ không có lượt nạp thì bỏ qua. Khi tắt service ghi
 * nốt cửa sổ đang mở (best-effort). Đăng ký bằng SchedulingConfigurer vì @Scheduled không nhận Duration dạng "15m".
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ForecastIngestionLogScheduler implements SchedulingConfigurer {

    private final ForecastRefreshTracker tracker;
    private final AppProperties props;

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        Duration interval = props.getForecast().getIngestionFlushInterval();
        if (interval == null || interval.isZero() || interval.isNegative()) {
            log.warn("app.forecast.ingestion-flush-interval không hợp lệ ({}), chỉ ghi nhật ký nạp dự báo khi tắt service",
                    interval);
            return;
        }
        registrar.addFixedDelayTask(new FixedDelayTask(this::flush, interval, interval));
    }

    /** Ghi cửa sổ hiện tại (nếu có lượt nạp); lỗi chỉ log. */
    public void flush() {
        try {
            tracker.flush(Instant.now());
        } catch (RuntimeException e) {
            log.warn("Không ghi được nhật ký nạp dự báo: {}", e.getMessage());
        }
    }

    @PreDestroy
    void flushOnShutdown() {
        flush();
    }
}
