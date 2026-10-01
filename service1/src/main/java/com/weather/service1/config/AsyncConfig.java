package com.weather.service1.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Executor cho việc nạp thời tiết lần đầu sau khi khởi động (không chặn startup); kích thước theo app.weather.executor.*.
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
}
