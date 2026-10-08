package com.weather.service2.service.impl;

import com.weather.service2.client.OpenMeteoForecastClient;
import com.weather.service2.component.ForecastRefreshPolicy;
import com.weather.service2.component.MetricsDerivation;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.constant.MetricsSchema;
import com.weather.service2.model.DailyForecast;
import com.weather.service2.model.HourlyForecast;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.repository.DailyForecastRepository;
import com.weather.service2.repository.HourlyForecastRepository;
import com.weather.service2.repository.HourlyForecastRepositoryCustom;
import com.weather.service2.service.ForecastIngestionService;
import com.weather.service2.service.ForecastSnapshotService;
import com.weather.service2.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Nạp dự báo từ Open-Meteo: chỉ gọi khi dữ liệu cũ (cửa sổ theo cấp vùng) hoặc thuộc phiên bản bộ chỉ số cũ; tính chỉ số thêm
 * (giờ: cloudBase, thunderRisk; ngày: tổng hợp từ giờ + Mặt Trăng), xóa bản cũ cùng nguồn rồi upsert bản mới.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ForecastIngestionServiceImpl implements ForecastIngestionService {

    private final OpenMeteoForecastClient client;
    private final HourlyForecastRepository hourlyRepository;
    private final DailyForecastRepository dailyRepository;
    private final ForecastSnapshotService snapshots;
    private final ForecastRefreshPolicy refreshPolicy;
    private final MetricsDerivation derivation;
    private final AppProperties props;

    @Override
    public Instant ensureFresh(String regionCode, double lat, double lon) {
        Instant now = Instant.now();
        HourlyForecastRepositoryCustom.LatestIssue latest = hourlyRepository
                .latestIssue(regionCode, ForecastSources.EXTERNAL_API, ForecastSources.OPEN_METEO).orElse(null);
        if (latest != null && MetricsSchema.isCurrent(latest.metricsVersion())
                && latest.issuedAt().isAfter(now.minus(refreshPolicy.refreshWindow(regionCode)))) {
            return latest.issuedAt();
        }
        OpenMeteoForecastClient.Forecast forecast =
                client.fetchForecast(new OpenMeteoForecastClient.Location(regionCode, lat, lon));
        Instant issuedAt = now;
        ZoneId zone = TimeUtils.zone(props.getForecast().getTimezone());

        List<HourlyForecast> hours = new ArrayList<>(forecast.hourly().size());
        Map<LocalDate, List<WeatherMetrics>> byDay = new HashMap<>();
        for (OpenMeteoForecastClient.HourlyPoint p : forecast.hourly()) {
            WeatherMetrics metrics = derivation.hourly(p.metrics());
            byDay.computeIfAbsent(TimeUtils.date(p.time(), zone), d -> new ArrayList<>()).add(metrics);
            hours.add(HourlyForecast.builder()
                    .regionCode(regionCode)
                    .forecastTime(p.time())
                    .issuedAt(issuedAt)
                    .metrics(metrics)
                    .metricsVersion(MetricsSchema.CURRENT_VERSION)
                    .sourceType(ForecastSources.EXTERNAL_API)
                    .sourceCode(ForecastSources.OPEN_METEO)
                    .createdAt(issuedAt)
                    .build());
        }
        List<DailyForecast> days = new ArrayList<>(forecast.daily().size());
        for (OpenMeteoForecastClient.DailyPoint p : forecast.daily()) {
            LocalDate date = LocalDate.parse(p.date());
            days.add(DailyForecast.builder()
                    .regionCode(regionCode)
                    .forecastDate(p.date())
                    .issuedAt(issuedAt)
                    .metrics(derivation.daily(p.metrics(), date, zone, byDay.getOrDefault(date, List.of())))
                    .metricsVersion(MetricsSchema.CURRENT_VERSION)
                    .sourceType(ForecastSources.EXTERNAL_API)
                    .sourceCode(ForecastSources.OPEN_METEO)
                    .createdAt(issuedAt)
                    .build());
        }

        // Giữ collection gọn: xóa các lượt dự báo cũ cùng nguồn (kể cả phiên bản bộ chỉ số cũ) trước khi ghi lượt mới.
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
