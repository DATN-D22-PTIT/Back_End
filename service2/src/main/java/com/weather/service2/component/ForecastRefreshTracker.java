package com.weather.service2.component;

import com.weather.service2.constant.ForecastJobs;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.constant.Ingestions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Gộp các lượt nạp dự báo Open-Meteo theo yêu cầu (ForecastIngestionService) thành MỘT bản raw_weather_ingestions mỗi cửa sổ
 * (app.forecast.ingestion-flush-interval) thay vì một bản mỗi request: đếm trong bộ nhớ (khóa ngắn, O(1) mỗi lượt), lịch
 * scheduler/ForecastIngestionLogScheduler gọi {@link #flush(Instant)}. Bản ghi: sourceCode OPEN_METEO, dataType JSON,
 * regionCode null, collectedAt = đầu cửa sổ, status FAILED chỉ khi mọi lượt trong cửa sổ đều lỗi, errorMessage = lỗi gần nhất,
 * content.summary = {refreshes, failures, regions, archived}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ForecastRefreshTracker {

    private final IngestionRecorder recorder;

    /** Cửa sổ đang gom; chỉ đọc / ghi khi giữ khóa this. */
    private Window window = new Window(Instant.now());

    /** Một lượt nạp thành công cho vùng (archived: đã ghi forecast_archive). */
    public synchronized void recordSuccess(String regionCode, boolean archived, long durationMs) {
        window.refreshes++;
        window.regions.add(regionCode);
        window.durationMs += Math.max(0, durationMs);
        if (archived) {
            window.archived++;
        }
    }

    /** Một lượt nạp lỗi (gọi nguồn hoặc ghi DB). */
    public synchronized void recordFailure(String regionCode, String error, long durationMs) {
        window.refreshes++;
        window.failures++;
        window.regions.add(regionCode);
        window.durationMs += Math.max(0, durationMs);
        window.lastError = regionCode + ": " + error;
    }

    /**
     * Đóng cửa sổ hiện tại (mở cửa sổ mới bắt đầu từ {@code now}) và ghi một bản raw_weather_ingestions nếu cửa sổ có lượt
     * nạp. Trả true nếu đã ghi.
     */
    public boolean flush(Instant now) {
        Window w;
        synchronized (this) {
            w = window;
            window = new Window(now);
        }
        if (w.refreshes == 0) {
            return false;
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("refreshes", w.refreshes);
        summary.put("failures", w.failures);
        summary.put("regions", w.regions.size());
        summary.put("archived", w.archived);
        String status = w.failures == w.refreshes ? Ingestions.FAILED : Ingestions.PROCESSED;
        String dataPath = "hourly_forecasts + daily_forecasts: " + w.refreshes + " lượt nạp, " + w.regions.size()
                + " vùng, " + w.archived + " bản forecast_archive";
        recorder.record(new IngestionRecorder.Entry(ForecastSources.OPEN_METEO, Ingestions.TYPE_JSON,
                ForecastJobs.FORECAST_REFRESH, w.start, status, dataPath, w.failures > 0 ? w.lastError : null,
                w.durationMs, summary));
        log.debug("Đã ghi nhật ký nạp dự báo: {} lượt, {} lỗi, {} vùng", w.refreshes, w.failures, w.regions.size());
        return true;
    }

    private static final class Window {
        private final Instant start;
        private final Set<String> regions = new HashSet<>();
        private int refreshes;
        private int failures;
        private int archived;
        private long durationMs;
        private String lastError;

        private Window(Instant start) {
            this.start = start;
        }
    }
}
