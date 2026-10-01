package com.weather.service1.scheduler;

import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.MongoCollections;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.service.GridService;
import com.weather.service1.service.WeatherIngestionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Lịch nạp thời tiết: tỉnh mỗi 15 phút, lưới mỗi 60 phút (cron trong app.weather.*, múi giờ Việt Nam).
 * Khi khởi động: ghi grid_points rồi chạy một lượt nạp bất đồng bộ (không chặn startup), bỏ qua nếu dữ liệu còn mới.
 * Mỗi lượt được giành qua {@link JobLockManager} theo khung app.weather.province-slot / grid-slot (phải bằng chu kỳ cron),
 * nên chạy nhiều instance cũng chỉ gọi Open-Meteo một lần mỗi lượt.
 * Tắt toàn bộ: {@code --app.weather.scheduler-enabled=false}; chỉ tắt lượt khi khởi động: {@code --app.weather.startup-fetch=false}.
 */
@Slf4j
@Component
@Order(20)
public class WeatherScheduler implements ApplicationRunner {

    private final WeatherIngestionService ingestion;
    private final GridService grid;
    private final AppProperties.Weather props;
    private final TaskExecutor executor;
    private final JobLockManager jobLockManager;

    public WeatherScheduler(WeatherIngestionService ingestion, GridService grid, AppProperties props,
                            @Qualifier("weatherTaskExecutor") TaskExecutor executor, JobLockManager jobLockManager) {
        this.ingestion = ingestion;
        this.grid = grid;
        this.props = props.getWeather();
        this.executor = executor;
        this.jobLockManager = jobLockManager;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            grid.persist();
        } catch (RuntimeException e) {
            log.warn("Không ghi được grid_points: {}", e.toString());
        }
        if (props.isSchedulerEnabled() && props.isStartupFetch()) {
            executor.execute(() -> {
                Duration provinceSlot = props.getProvinceSlot();
                if (isFresh(MongoCollections.REGION_WEATHER_CURRENT, ingestion::latestProvinceUpdate, provinceSlot)) {
                    log.info("Thời tiết tỉnh còn mới (< {} phút), bỏ qua lượt nạp khi khởi động", provinceSlot.toMinutes());
                } else if (jobLockManager.tryAcquire(WeatherJobs.PROVINCE_CURRENT, provinceSlot, Instant.now())) {
                    ingestion.runProvinceJob();
                }
                Duration gridSlot = props.getGridSlot();
                if (isFresh(MongoCollections.WEATHER_GRID_DATA, ingestion::latestGridObservation, gridSlot)) {
                    log.info("Thời tiết lưới còn mới (< {} phút), bỏ qua lượt nạp khi khởi động", gridSlot.toMinutes());
                } else if (jobLockManager.tryAcquire(WeatherJobs.GRID_CURRENT, gridSlot, Instant.now())) {
                    ingestion.runGridJob();
                }
            });
        }
    }

    @Scheduled(cron = "${app.weather.province-cron:0 */15 * * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void provinceJob() {
        if (props.isSchedulerEnabled() && jobLockManager.tryAcquire(WeatherJobs.PROVINCE_CURRENT, props.getProvinceSlot(), Instant.now())) {
            ingestion.runProvinceJob();
        }
    }

    @Scheduled(cron = "${app.weather.grid-cron:0 5 * * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void gridJob() {
        if (props.isSchedulerEnabled() && jobLockManager.tryAcquire(WeatherJobs.GRID_CURRENT, props.getGridSlot(), Instant.now())) {
            ingestion.runGridJob();
        }
    }

    /** Bản ghi mới nhất của collection ({@code latest}: mốc thời gian của bản ghi đó) nằm trong vòng {@code window}. Lỗi -> coi như không mới. */
    private boolean isFresh(String collection, Supplier<Optional<Instant>> latest, Duration window) {
        try {
            Instant at = latest.get().orElse(null);
            return at != null && at.isAfter(Instant.now().minus(window));
        } catch (RuntimeException e) {
            log.debug("Không kiểm tra được độ mới của {}: {}", collection, e.getMessage());
            return false;
        }
    }
}
