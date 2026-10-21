package com.weather.service1.component;

import com.weather.service1.constant.DataSourceStatus;
import com.weather.service1.model.RawWeatherIngestion;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.repository.RawWeatherIngestionRepository;
import com.weather.service1.repository.WeatherDataSourceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * Ghi nhật ký một lượt thu thập (raw_weather_ingestions, mỗi lượt job một bản) và trạng thái nguồn (weather_data_sources:
 * status / lastSyncAt) cho mọi job nạp dữ liệu (Open-Meteo forecast / marine / flood, GDACS). Lỗi ghi chỉ ghi log, không làm
 * hỏng job.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IngestionRecorder {

    public static final String PROCESSED = "PROCESSED";
    public static final String FAILED = "FAILED";

    private final RawWeatherIngestionRepository rawRepository;
    private final WeatherDataSourceRepository dataSourceRepository;

    /** Một bản raw_weather_ingestions (dataType JSON) cho lượt {@code job} bắt đầu lúc {@code started}. */
    public void record(String sourceCode, String job, Instant started, String status, String error, Map<String, Object> summary) {
        try {
            Instant now = Instant.now();
            rawRepository.insert(RawWeatherIngestion.builder()
                    .sourceCode(sourceCode)
                    .dataType("JSON")
                    .collectedAt(started)
                    .regionCode(null)
                    .status(status)
                    .dataPath(null)
                    .errorMessage(error == null ? null : truncate(error, 500))
                    .processedAt(now)
                    .createdAt(now)
                    .content(new RawWeatherIngestion.Content(job, "service1", now.toEpochMilli() - started.toEpochMilli(), summary))
                    .build());
        } catch (RuntimeException e) {
            log.warn("Không ghi được raw_weather_ingestions: {}", e.getMessage());
        }
    }

    /**
     * Cập nhật trạng thái nguồn sau một lượt (ACTIVE + lastSyncAt khi thành công, ERROR khi lỗi; nguồn INACTIVE giữ nguyên
     * trạng thái); chưa có bản ghi thì tạo.
     */
    public void markSource(WeatherDataSource onInsert, boolean ok) {
        try {
            dataSourceRepository.updateSyncStatus(onInsert, ok ? DataSourceStatus.ACTIVE : DataSourceStatus.ERROR, ok, Instant.now());
        } catch (RuntimeException e) {
            log.warn("Không cập nhật được weather_data_sources {}: {}", onInsert.getId(), e.getMessage());
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
