package com.weather.service1.scheduler;

import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.service.NewsService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Đọc RSS tin thời tiết theo app.news.cron (mặc định 15 phút) và một lần sau khi khởi động. Tắt khi
 * app.weather.scheduler-enabled = false hoặc app.news.enabled = false; khóa job_locks để nhiều instance không đọc trùng.
 */
@Slf4j
@Component
public class NewsScheduler {

    private final NewsService news;
    private final AppProperties props;
    private final JobLockManager jobLockManager;
    private final TaskExecutor executor;

    public NewsScheduler(NewsService news, AppProperties props, JobLockManager jobLockManager,
                         @Qualifier("weatherTaskExecutor") TaskExecutor executor) {
        this.news = news;
        this.props = props;
        this.jobLockManager = jobLockManager;
        this.executor = executor;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (enabled() && props.getWeather().isStartupFetch()) {
            executor.execute(this::refresh);
        }
    }

    @Scheduled(cron = "${app.news.cron:0 */15 * * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void scheduled() {
        if (enabled()) {
            refresh();
        }
    }

    private void refresh() {
        if (jobLockManager.tryAcquire(WeatherJobs.WEATHER_NEWS, props.getNews().getSlot(), Instant.now())) {
            news.runRefreshJob();
        }
    }

    private boolean enabled() {
        return props.getWeather().isSchedulerEnabled() && props.getNews().isEnabled();
    }
}
