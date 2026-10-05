package com.weather.service2.service.impl;

import com.weather.service2.client.OpenMeteoForecastClient;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.model.DailyForecast;
import com.weather.service2.model.HourlyForecast;
import com.weather.service2.repository.DailyForecastRepository;
import com.weather.service2.repository.HourlyForecastRepository;
import com.weather.service2.service.ForecastIngestionService;
import com.weather.service2.service.ForecastSnapshotService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/** Nạp dự báo từ Open-Meteo: chỉ gọi khi dữ liệu cũ, xóa bản cũ cùng nguồn rồi upsert bản mới. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForecastIngestionServiceImpl implements ForecastIngestionService {

    private final OpenMeteoForecastClient client;
    private final HourlyForecastRepository hourlyRepository;
    private final DailyForecastRepository dailyRepository;
    private final ForecastSnapshotService snapshots;
    private final AppProperties props;

    @Override
    public Instant ensureFresh(String regionCode, double lat, double lon) {
        Instant now = Instant.now();
        Instant latest = hourlyRepository.latestIssuedAt(regionCode, ForecastSources.EXTERNAL_API, ForecastSources.OPEN_METEO)
                .orElse(null);
        if (latest != null && latest.isAfter(now.minus(props.getForecast().getRefreshWindow()))) {
            return latest;
        }
        OpenMeteoForecastClient.Forecast forecast =
                client.fetchForecast(new OpenMeteoForecastClient.Location(regionCode, lat, lon));
        Instant issuedAt = now;

        List<HourlyForecast> hours = forecast.hourly().stream()
                .map(p -> HourlyForecast.builder()
                        .regionCode(regionCode)
                        .forecastTime(p.time())
                        .issuedAt(issuedAt)
                        .metrics(p.metrics())
                        .sourceType(ForecastSources.EXTERNAL_API)
                        .sourceCode(ForecastSources.OPEN_METEO)
                        .createdAt(issuedAt)
                        .build())
                .toList();
        List<DailyForecast> days = forecast.daily().stream()
                .map(p -> DailyForecast.builder()
                        .regionCode(regionCode)
                        .forecastDate(p.date())
                        .issuedAt(issuedAt)
                        .metrics(p.metrics())
                        .sourceType(ForecastSources.EXTERNAL_API)
                        .sourceCode(ForecastSources.OPEN_METEO)
                        .createdAt(issuedAt)
                        .build())
                .toList();

        // Giữ collection gọn: xóa các lượt dự báo cũ cùng nguồn trước khi ghi lượt mới.
        hourlyRepository.deleteOlderThan(regionCode, ForecastSources.EXTERNAL_API, ForecastSources.OPEN_METEO, issuedAt);
        dailyRepository.deleteOlderThan(regionCode, ForecastSources.EXTERNAL_API, ForecastSources.OPEN_METEO, issuedAt);
        hourlyRepository.upsertAll(hours);
        dailyRepository.upsertAll(days);
        snapshots.refreshHourly(regionCode);
        snapshots.refreshDaily(regionCode);
        log.debug("Đã nạp dự báo Open-Meteo cho {}: {} giờ, {} ngày", regionCode, hours.size(), days.size());
        return issuedAt;
    }
}
