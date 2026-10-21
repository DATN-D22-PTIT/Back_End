package com.weather.service2.component;

import com.weather.service2.constant.Ingestions;
import com.weather.service2.model.RawWeatherIngestion;
import com.weather.service2.model.WeatherDataSource;
import com.weather.service2.repository.RawWeatherIngestionRepository;
import com.weather.service2.repository.WeatherDataSourceRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;

/**
 * Ghi nhật ký thu thập (raw_weather_ingestions, cùng hình dạng với service1) và trạng thái nguồn (weather_data_sources) cho
 * job của service2. Lỗi ghi chỉ ghi log, không làm hỏng job.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class IngestionRecorder {

    private final RawWeatherIngestionRepository rawRepository;
    private final WeatherDataSourceRepository dataSourceRepository;

    /** Thông tin một bản raw_weather_ingestions; collectedAt = lúc bắt đầu lượt (hoặc đầu cửa sổ gộp). */
    public record Entry(String sourceCode, String dataType, String job, Instant collectedAt, String status,
                        String dataPath, String error, long durationMs, Map<String, Object> summary) {
    }

    /** Thêm một bản raw_weather_ingestions (regionCode = null: lượt áp dụng cho nhiều vùng). */
    public void record(Entry e) {
        try {
            Instant now = Instant.now();
            rawRepository.insert(RawWeatherIngestion.builder()
                    .sourceCode(e.sourceCode())
                    .dataType(e.dataType())
                    .collectedAt(e.collectedAt())
                    .regionCode(null)
                    .status(e.status())
                    .dataPath(e.dataPath())
                    .errorMessage(truncate(e.error()))
                    .processedAt(now)
                    .createdAt(now)
                    .content(new RawWeatherIngestion.Content(e.job(), Ingestions.SERVICE, e.durationMs(), e.summary()))
                    .build());
        } catch (RuntimeException ex) {
            log.warn("Không ghi được raw_weather_ingestions ({} {}): {}", e.sourceCode(), e.job(), ex.getMessage());
        }
    }

    /**
     * Cập nhật trạng thái nguồn sau một lượt: thành công -> ACTIVE + lastSyncAt, lỗi -> ERROR; nguồn INACTIVE giữ nguyên
     * trạng thái (chỉ cập nhật lastSyncAt khi thành công); chưa có bản ghi thì tạo từ {@code onInsert}.
     */
    public void markSource(WeatherDataSource onInsert, boolean ok) {
        try {
            dataSourceRepository.updateSyncStatus(onInsert, ok ? Ingestions.SOURCE_ACTIVE : Ingestions.SOURCE_ERROR, ok,
                    Instant.now());
        } catch (RuntimeException e) {
            log.warn("Không cập nhật được weather_data_sources {}: {}", onInsert.getId(), e.getMessage());
        }
    }

    private static String truncate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() <= Ingestions.MAX_ERROR_LENGTH ? s : s.substring(0, Ingestions.MAX_ERROR_LENGTH);
    }
}
