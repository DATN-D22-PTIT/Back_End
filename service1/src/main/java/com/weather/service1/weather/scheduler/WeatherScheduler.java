package com.weather.service1.weather.scheduler;

import com.weather.service1.boundary.GeoSeeder;
import com.weather.service1.config.AppProperties;
import com.weather.service1.weather.service.GridService;
import com.weather.service1.weather.service.WeatherIngestionService;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.task.TaskExecutor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/**
 * Lịch nạp thời tiết: tỉnh mỗi 15 phút, lưới mỗi 60 phút (cron trong app.weather.*, múi giờ Việt Nam).
 * Khi khởi động: ghi grid_points rồi chạy một lượt nạp bất đồng bộ (không chặn startup), bỏ qua nếu dữ liệu còn mới.
 * Mỗi lượt được giành qua {@link JobLock}, nên chạy nhiều instance cũng chỉ gọi Open-Meteo một lần mỗi lượt.
 * Tắt toàn bộ: {@code --app.weather.scheduler-enabled=false}; chỉ tắt lượt khi khởi động: {@code --app.weather.startup-fetch=false}.
 */
@Slf4j
@Component
@Order(20)
public class WeatherScheduler implements ApplicationRunner {

    static final String PROVINCE_JOB = "PROVINCE_CURRENT";
    static final String GRID_JOB = "GRID_CURRENT";
    static final Duration PROVINCE_SLOT = Duration.ofMinutes(15);
    static final Duration GRID_SLOT = Duration.ofMinutes(60);

    private final WeatherIngestionService ingestion;
    private final GridService grid;
    private final AppProperties.Weather props;
    private final TaskExecutor executor;
    private final JobLock lock;
    private final MongoTemplate mongo;

    public WeatherScheduler(WeatherIngestionService ingestion, GridService grid, AppProperties props,
                            @Qualifier("weatherTaskExecutor") TaskExecutor executor, JobLock lock, MongoTemplate mongo) {
        this.ingestion = ingestion;
        this.grid = grid;
        this.props = props.getWeather();
        this.executor = executor;
        this.lock = lock;
        this.mongo = mongo;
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
                if (isFresh("region_weather_current", "updatedAt", PROVINCE_SLOT)) {
                    log.info("Thời tiết tỉnh còn mới (< {} phút), bỏ qua lượt nạp khi khởi động", PROVINCE_SLOT.toMinutes());
                } else if (lock.tryAcquire(PROVINCE_JOB, PROVINCE_SLOT, Instant.now())) {
                    ingestion.runProvinceJob();
                }
                if (isFresh(GeoSeeder.GRID_DATA, "observedAt", GRID_SLOT)) {
                    log.info("Thời tiết lưới còn mới (< {} phút), bỏ qua lượt nạp khi khởi động", GRID_SLOT.toMinutes());
                } else if (lock.tryAcquire(GRID_JOB, GRID_SLOT, Instant.now())) {
                    ingestion.runGridJob();
                }
            });
        }
    }

    @Scheduled(cron = "${app.weather.province-cron:0 */15 * * * *}", zone = "Asia/Ho_Chi_Minh")
    public void provinceJob() {
        if (props.isSchedulerEnabled() && lock.tryAcquire(PROVINCE_JOB, PROVINCE_SLOT, Instant.now())) {
            ingestion.runProvinceJob();
        }
    }

    @Scheduled(cron = "${app.weather.grid-cron:0 5 * * * *}", zone = "Asia/Ho_Chi_Minh")
    public void gridJob() {
        if (props.isSchedulerEnabled() && lock.tryAcquire(GRID_JOB, GRID_SLOT, Instant.now())) {
            ingestion.runGridJob();
        }
    }

    /** Bản ghi mới nhất của collection có {@code field} trong vòng {@code window}. Lỗi -> coi như không mới. */
    private boolean isFresh(String collection, String field, Duration window) {
        try {
            Document latest = mongo.getCollection(collection).find()
                    .sort(new Document(field, -1)).projection(new Document(field, 1)).limit(1).first();
            Date at = latest == null ? null : latest.getDate(field);
            return at != null && at.toInstant().isAfter(Instant.now().minus(window));
        } catch (RuntimeException e) {
            log.debug("Không kiểm tra được độ mới của {}: {}", collection, e.getMessage());
            return false;
        }
    }
}
