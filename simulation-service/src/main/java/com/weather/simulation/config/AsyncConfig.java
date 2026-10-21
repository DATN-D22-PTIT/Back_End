package com.weather.simulation.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

/**
 * Thread pool có giới hạn cho việc chạy nền: chạy mô phỏng (app.simulation.executor) và sinh file Excel
 * (app.exports.executor). Hàng đợi đầy -> TaskRejectedException, service trả 503 thay vì nhận thêm việc.
 */
@Configuration
public class AsyncConfig {

    public static final String SIMULATION_EXECUTOR = "simulationExecutor";
    public static final String EXPORT_EXECUTOR = "exportExecutor";

    @Bean(name = SIMULATION_EXECUTOR)
    public ThreadPoolTaskExecutor simulationExecutor(AppProperties props) {
        return executor(props.getSimulation().getExecutor(), "simulation-");
    }

    @Bean(name = EXPORT_EXECUTOR)
    public ThreadPoolTaskExecutor exportExecutor(AppProperties props) {
        return executor(props.getExports().getExecutor(), "export-");
    }

    private static ThreadPoolTaskExecutor executor(AppProperties.Executor cfg, String prefix) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        int core = Math.max(1, cfg.getCorePoolSize());
        executor.setCorePoolSize(core);
        executor.setMaxPoolSize(Math.max(core, cfg.getMaxPoolSize()));
        executor.setQueueCapacity(Math.max(0, cfg.getQueueCapacity()));
        executor.setThreadNamePrefix(prefix);
        executor.setWaitForTasksToCompleteOnShutdown(false);
        // initialize() do Spring gọi (afterPropertiesSet).
        return executor;
    }
}
