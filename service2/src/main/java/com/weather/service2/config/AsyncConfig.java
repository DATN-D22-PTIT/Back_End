package com.weather.service2.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Executor nhỏ, có giới hạn hàng đợi cho job chạy thủ công qua /internal/jobs (không chặn request HTTP); kích thước theo
 * app.jobs.executor.*. Hàng đợi đầy -> lượt mới bị từ chối (service trả started = false).
 */
@Configuration
public class AsyncConfig {

    public static final String JOB_EXECUTOR = "jobTaskExecutor";

    @Bean(name = JOB_EXECUTOR)
    public ThreadPoolTaskExecutor jobTaskExecutor(AppProperties props) {
        AppProperties.Executor pool = props.getJobs().getExecutor();
        int core = Math.max(1, pool.getCoreSize());
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(core);
        executor.setMaxPoolSize(Math.max(core, pool.getMaxSize()));
        executor.setQueueCapacity(Math.max(0, pool.getQueueCapacity()));
        executor.setThreadNamePrefix("s2-job-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.initialize();
        return executor;
    }
}
