package com.weather.service2.mapper;

import com.weather.service2.constant.ForecastSources;
import com.weather.service2.constant.MetricsSchema;
import com.weather.service2.model.ForecastArchive;
import com.weather.service2.model.HourlyForecast;
import com.weather.service2.model.WeatherMetrics;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Dựng document forecast_archive từ các mốc giờ của một lượt phát hành (model/HourlyForecast). Thuần: không truy cập DB.
 * Chuỗi bắt đầu tại giờ phát hành (issuedAt làm tròn xuống giờ), bước 1 giờ, dài tối đa maxLeadHours và không quá mốc dự báo
 * cuối cùng; giờ thiếu trong lượt -> null ở mọi mảng. Giá trị giữ nguyên đơn vị của metrics.
 */
@Component
public class ForecastArchiveMapper {

    public static final int STEP_HOURS = 1;

    public Optional<ForecastArchive> toArchive(String regionCode, Instant issuedAt, List<HourlyForecast> hours,
                                               int maxLeadHours, Instant createdAt) {
        if (issuedAt == null || hours == null || hours.isEmpty() || maxLeadHours < 1) {
            return Optional.empty();
        }
        Map<Instant, WeatherMetrics> byTime = new HashMap<>();
        Instant last = null;
        for (HourlyForecast h : hours) {
            if (h.getForecastTime() == null) {
                continue;
            }
            byTime.put(h.getForecastTime(), h.getMetrics());
            if (last == null || h.getForecastTime().isAfter(last)) {
                last = h.getForecastTime();
            }
        }
        Instant start = issuedAt.truncatedTo(ChronoUnit.HOURS);
        if (last == null || last.isBefore(start)) {
            return Optional.empty();
        }
        int lead = (int) Math.min(maxLeadHours, Duration.between(start, last).toHours() / STEP_HOURS + 1);
        List<WeatherMetrics> row = new ArrayList<>(lead);
        for (int i = 0; i < lead; i++) {
            row.add(byTime.get(start.plus(Duration.ofHours((long) i * STEP_HOURS))));
        }
        ForecastArchive.Series series = new ForecastArchive.Series(
                column(row, WeatherMetrics::temp),
                column(row, WeatherMetrics::humidity),
                column(row, WeatherMetrics::precipitation),
                column(row, WeatherMetrics::windSpeed),
                column(row, WeatherMetrics::pressure),
                column(row, WeatherMetrics::cloudCover),
                column(row, WeatherMetrics::dewPoint),
                column(row, WeatherMetrics::windDirection),
                column(row, WeatherMetrics::windGusts),
                column(row, WeatherMetrics::weatherCode));
        return Optional.of(ForecastArchive.builder()
                .regionCode(regionCode)
                .issuedAt(issuedAt)
                .sourceType(ForecastSources.EXTERNAL_API)
                .sourceCode(ForecastSources.OPEN_METEO)
                .startTime(start)
                .stepHours(STEP_HOURS)
                .leadHours(lead)
                .series(series)
                .metricsVersion(MetricsSchema.CURRENT_VERSION)
                .createdAt(createdAt)
                .build());
    }

    /** Một cột chỉ số; mốc thiếu (metrics null) -> null. */
    private static <T> List<T> column(List<WeatherMetrics> row, Function<WeatherMetrics, T> field) {
        List<T> out = new ArrayList<>(row.size());
        for (WeatherMetrics m : row) {
            out.add(m == null ? null : field.apply(m));
        }
        return out;
    }
}
