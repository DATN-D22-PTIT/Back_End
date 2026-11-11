package com.weather.service1.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Executor cho việc nạp thời tiết lần đầu sau khi khởi động (không chặn startup; app.weather.executor.*) và gửi thông báo
 * đẩy (app.notification.push.threads / queue-capacity).
 */
@Configuration
public class AsyncConfig {

    @Bean(name = "weatherTaskExecutor")
    public ThreadPoolTaskExecutor weatherTaskExecutor(AppProperties props) {
        AppProperties.ExecutorProps pool = props.getWeather().getExecutor();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(pool.getCoreSize());
        executor.setMaxPoolSize(pool.getMaxSize());
        executor.setQueueCapacity(pool.getQueueCapacity());
        executor.setThreadNamePrefix("weather-job-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }

    /** Gửi thông báo đẩy (FCM) ở nền để job sinh thông báo / API broadcast không phải chờ (app.notification.push.*). */
    @Bean(name = "pushTaskExecutor")
    public ThreadPoolTaskExecutor pushTaskExecutor(AppProperties props) {
        AppProperties.PushProps push = props.getNotification().getPush();
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(Math.max(1, push.getThreads()));
        executor.setMaxPoolSize(Math.max(1, push.getThreads()));
        executor.setQueueCapacity(Math.max(1, push.getQueueCapacity()));
        executor.setThreadNamePrefix("push-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}
