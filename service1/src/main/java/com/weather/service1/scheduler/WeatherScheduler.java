package com.weather.service1.scheduler;

import com.weather.service1.component.DataSourceGuard;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.MongoCollections;
import com.weather.service1.constant.WeatherJobs;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.service.FloodService;
import com.weather.service1.service.GridService;
import com.weather.service1.service.MarineService;
import com.weather.service1.service.NotificationDispatchService;
import com.weather.service1.service.StormService;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Lịch nạp dữ liệu (cron trong app.*, múi giờ Việt Nam):
 * <ul>
 *   <li>thời tiết tỉnh mỗi 15 phút (app.weather.province-cron);</li>
 *   <li>dự báo lưới + điểm tỉnh 48 giờ mỗi 3 giờ (app.weather.grid-forecast-cron; thay job lưới "hiện tại" mỗi giờ);</li>
 *   <li>cảnh báo 34 tỉnh từ dự báo theo giờ của service2 mỗi giờ (app.advisory.forecast-cron);</li>
 *   <li>dự báo biển mỗi 3 giờ (app.marine.cron), bão GDACS mỗi 30 phút (app.storm.cron), lũ sông hằng ngày (app.flood.cron),
 *       ngưỡng lưu lượng mỗi 4 giờ cho trạm còn thiếu (app.flood.threshold-cron); xong mỗi job này thì đánh giá lại cảnh báo.</li>
 *   <li>sau mỗi lượt làm mới / đánh giá lại cảnh báo: sinh thông báo cảnh báo + mưa giờ đi làm; bản tin sáng hằng ngày
 *       (app.notification.daily-summary-cron, mặc định 06:30).</li>
 * </ul>
 * Khi khởi động: ghi grid_points rồi chạy một lượt nạp bất đồng bộ (không chặn startup), bỏ qua nguồn có dữ liệu còn mới.
 * Mỗi lượt được giành qua {@link JobLockManager} theo khung slot của job (phải bằng chu kỳ cron), nên chạy nhiều instance cũng
 * chỉ gọi nguồn ngoài một lần mỗi lượt. Nguồn bị quản trị viên tắt (weather_data_sources.status = INACTIVE) thì job của nguồn đó
 * bỏ lượt (ghi log INFO, không giành khóa, không ghi gì). Lượt job tỉnh / dự báo lưới thất bại được chạy lại tối đa
 * app.weather.job-retries lần trong cùng lượt. Tắt toàn bộ: {@code --app.weather.scheduler-enabled=false}; chỉ tắt
 * lượt khi khởi động:
 * {@code --app.weather.startup-fetch=false}.
 */
@Slf4j
@Component
@Order(20)
public class WeatherScheduler implements ApplicationRunner {

    private final WeatherIngestionService ingestion;
    private final AdvisoryService advisories;
    private final MarineService marine;
    private final StormService storms;
    private final FloodService floods;
    private final GridService grid;
    private final NotificationDispatchService notifications;
    private final AppProperties app;
    private final AppProperties.Weather props;
    private final TaskExecutor executor;
    private final JobLockManager jobLockManager;
    private final DataSourceGuard sourceGuard;

    public WeatherScheduler(WeatherIngestionService ingestion, AdvisoryService advisories, MarineService marine,
                            StormService storms, FloodService floods, GridService grid, NotificationDispatchService notifications,
                            AppProperties props, @Qualifier("weatherTaskExecutor") TaskExecutor executor,
                            JobLockManager jobLockManager, DataSourceGuard sourceGuard) {
        this.ingestion = ingestion;
        this.advisories = advisories;
        this.marine = marine;
        this.storms = storms;
        this.floods = floods;
        this.grid = grid;
        this.notifications = notifications;
        this.app = props;
        this.props = props.getWeather();
        this.executor = executor;
        this.jobLockManager = jobLockManager;
        this.sourceGuard = sourceGuard;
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
                startup(WeatherDataSource.OPEN_METEO, MongoCollections.REGION_WEATHER_CURRENT, WeatherJobs.PROVINCE_CURRENT,
                        props.getProvinceSlot(), ingestion::latestProvinceUpdate,
                        () -> runWithRetry(WeatherJobs.PROVINCE_CURRENT, props.getProvinceSlot(), ingestion::runProvinceJob));
                startup(WeatherDataSource.OPEN_METEO, MongoCollections.WEATHER_GRID_FORECAST, WeatherJobs.GRID_FORECAST,
                        props.getGridForecastSlot(), ingestion::latestGridForecastIssue,
                        () -> runWithRetry(WeatherJobs.GRID_FORECAST, props.getGridForecastSlot(), ingestion::runGridForecastJob));
                startup(WeatherDataSource.OPEN_METEO_MARINE, MongoCollections.MARINE_FORECASTS, WeatherJobs.MARINE_FORECAST,
                        app.getMarine().getSlot(), marine::latestIssue, marine::runRefreshJob);
                startup(WeatherDataSource.GDACS, MongoCollections.TROPICAL_CYCLONES, WeatherJobs.STORM_TRACKS,
                        app.getStorm().getSlot(), storms::latestFetch, storms::runRefreshJob);
                startup(WeatherDataSource.OPEN_METEO_FLOOD, MongoCollections.RIVER_DISCHARGE, WeatherJobs.FLOOD_DISCHARGE,
                        app.getFlood().getSlot(), floods::latestIssue, floods::runRefreshJob);
                // Khóa job_locks theo lượt: instance khác đã làm mới cảnh báo trong lượt này thì bỏ qua.
                runAdvisorySlot(Instant.now());
            });
        }
    }

    @Scheduled(cron = "${app.weather.province-cron:0 */15 * * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void provinceJob() {
        if (props.isSchedulerEnabled() && sourceActive(WeatherDataSource.OPEN_METEO, WeatherJobs.PROVINCE_CURRENT)
                && jobLockManager.tryAcquire(WeatherJobs.PROVINCE_CURRENT, props.getProvinceSlot(), Instant.now())) {
            runWithRetry(WeatherJobs.PROVINCE_CURRENT, props.getProvinceSlot(), ingestion::runProvinceJob);
        }
    }

    @Scheduled(cron = "${app.weather.grid-forecast-cron:0 5 */3 * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void gridForecastJob() {
        if (props.isSchedulerEnabled() && sourceActive(WeatherDataSource.OPEN_METEO, WeatherJobs.GRID_FORECAST)
                && jobLockManager.tryAcquire(WeatherJobs.GRID_FORECAST, props.getGridForecastSlot(), Instant.now())) {
            runWithRetry(WeatherJobs.GRID_FORECAST, props.getGridForecastSlot(), ingestion::runGridForecastJob);
        }
    }

    @Scheduled(cron = "${app.advisory.forecast-cron:0 10 * * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void advisoryJob() {
        if (props.isSchedulerEnabled()) {
            runAdvisorySlot(Instant.now());
        }
    }

    @Scheduled(cron = "${app.marine.cron:0 15 */3 * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void marineJob() {
        runHazardJob(WeatherDataSource.OPEN_METEO_MARINE, WeatherJobs.MARINE_FORECAST, app.getMarine().getSlot(),
                marine::runRefreshJob);
    }

    @Scheduled(cron = "${app.storm.cron:0 */30 * * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void stormJob() {
        runHazardJob(WeatherDataSource.GDACS, WeatherJobs.STORM_TRACKS, app.getStorm().getSlot(), storms::runRefreshJob);
    }

    @Scheduled(cron = "${app.flood.cron:0 30 6 * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void floodJob() {
        runHazardJob(WeatherDataSource.OPEN_METEO_FLOOD, WeatherJobs.FLOOD_DISCHARGE, app.getFlood().getSlot(),
                floods::runRefreshJob);
    }

    @Scheduled(cron = "${app.flood.threshold-cron:0 40 */4 * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void floodThresholdJob() {
        runHazardJob(WeatherDataSource.OPEN_METEO_FLOOD, WeatherJobs.FLOOD_THRESHOLDS, app.getFlood().getThresholdSlot(),
                floods::runThresholdJob);
    }

    /** Bản tin sáng (thông báo DAILY_SUMMARY): một lượt mỗi app.notification.daily-summary-slot trên mọi instance. */
    @Scheduled(cron = "${app.notification.daily-summary-cron:0 30 6 * * *}", zone = "${app.weather.timezone:Asia/Ho_Chi_Minh}")
    public void dailySummaryJob() {
        if (props.isSchedulerEnabled() && jobLockManager.tryAcquire(WeatherJobs.NOTIFICATION_DAILY_SUMMARY,
                app.getNotification().getDailySummarySlot(), Instant.now())) {
            notifications.dispatchDailySummaries();
        }
    }

    /** Chạy job Open-Meteo (lượt đã giành); thất bại (0 bản ghi) thì hẹn chạy lại, xem {@link #scheduleRetry}. */
    private int runWithRetry(String job, Duration slot, IntSupplier run) {
        Instant slotStart = JobLockManager.slotStart(slot, Instant.now());
        int written = run.getAsInt();
        if (written == 0) {
            scheduleRetry(job, slot, slotStart, run, 1);
        }
        return written;
    }

    /**
     * Hẹn chạy lại lần {@code attempt} sau app.weather.job-retry-delay, tối đa app.weather.job-retries lần. Chờ ngoài luồng lịch
     * (không chặn job khác). Đã sang lượt sau (lượt đó tự chạy theo cron) hoặc nguồn vừa bị tắt thì thôi.
     */
    private void scheduleRetry(String job, Duration slot, Instant slotStart, IntSupplier run, int attempt) {
        if (attempt > props.getJobRetries()) {
            return;
        }
        log.info("Job {} thất bại, chạy lại lần {}/{} sau {} giây", job, attempt, props.getJobRetries(),
                props.getJobRetryDelay().toSeconds());
        CompletableFuture.delayedExecutor(props.getJobRetryDelay().toMillis(), TimeUnit.MILLISECONDS, executor).execute(() -> {
            if (JobLockManager.slotStart(slot, Instant.now()).equals(slotStart)
                    && sourceActive(WeatherDataSource.OPEN_METEO, job) && run.getAsInt() == 0) {
                scheduleRetry(job, slot, slotStart, run, attempt + 1);
            }
        });
    }

    /**
     * Giành lượt rồi chạy job dữ liệu nguy hiểm (biển, bão, lũ); chạy xong (kể cả không còn bão nào) thì đánh giá lại cảnh báo
     * ngay, không chờ cache cảnh báo hết hạn, rồi sinh thông báo theo cảnh báo mới.
     */
    private void runHazardJob(String sourceCode, String job, Duration slot, IntSupplier run) {
        if (props.isSchedulerEnabled() && sourceActive(sourceCode, job) && jobLockManager.tryAcquire(job, slot, Instant.now())
                && run.getAsInt() >= 0) {
            advisories.refresh();
            notifications.dispatchAdvisories();
        }
    }

    /**
     * Khi khởi động: nguồn INACTIVE hoặc dữ liệu còn mới (mốc mới nhất trong {@code slot}) thì bỏ qua, không thì giành lượt và
     * chạy.
     */
    private void startup(String sourceCode, String collection, String job, Duration slot, Supplier<Optional<Instant>> latest,
                         IntSupplier run) {
        if (!sourceActive(sourceCode, job)) {
            return;
        }
        if (isFresh(collection, latest, slot)) {
            log.info("{} còn mới (< {} phút), bỏ qua lượt nạp khi khởi động", collection, slot.toMinutes());
        } else if (jobLockManager.tryAcquire(job, slot, Instant.now())) {
            run.getAsInt();
        }
    }

    /** Giành lượt làm mới cảnh báo chứa {@code now}, lấy dự báo theo giờ 34 tỉnh từ service2 rồi sinh thông báo. */
    private void runAdvisorySlot(Instant now) {
        if (jobLockManager.tryAcquire(WeatherJobs.ADVISORY_REFRESH, app.getAdvisory().getForecastSlot(), now)
                && advisories.runRefreshJob() >= 0) {
            notifications.dispatchAdvisories();
        }
    }

    /** false (kèm log INFO) khi nguồn {@code sourceCode} của job bị quản trị viên tắt (INACTIVE): job bỏ lượt này. */
    private boolean sourceActive(String sourceCode, String job) {
        if (sourceGuard.isInactive(sourceCode)) {
            log.info("Nguồn {} đang INACTIVE, bỏ qua lượt job {}", sourceCode, job);
            return false;
        }
        return true;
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
