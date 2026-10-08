package com.weather.service2.service.impl;

import com.weather.service2.client.OpenMeteoForecastClient;
import com.weather.service2.component.MetricsDerivation;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.constant.MetricsSchema;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.ObservedWeatherHistory;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import com.weather.service2.repository.ObservedWeatherHistoryRepository;
import com.weather.service2.service.ObservationIngestionService;
import com.weather.service2.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * Nạp quan trắc từ Open-Meteo Archive (ARCHIVE_VARIABLES) cho từng tỉnh (tâm tỉnh) vào observed_weather_history.
 * Mỗi lượt GHI ĐÈ các giờ đã lưu trong khoảng nạp lại: số liệu gần đây của Archive còn được hiệu chỉnh, và bản phiên bản 1
 * (pressure = áp suất mặt đất) được thay bằng bản hiện hành (pressure = mực biển) nên đối chiếu không trộn hai loại áp suất.
 * Mốc không có số liệu nào (Archive chưa có) không ghi đè bản đã lưu.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ObservationIngestionServiceImpl implements ObservationIngestionService {

    private final OpenMeteoForecastClient client;
    private final AdministrativeBoundaryRepository boundaryRepository;
    private final ObservedWeatherHistoryRepository historyRepository;
    private final MetricsDerivation derivation;
    private final AppProperties props;

    @Override
    public int ingestRecent() {
        ZoneId zone = TimeUtils.zone(props.getForecast().getTimezone());
        LocalDate today = TimeUtils.date(Instant.now(), zone);
        LocalDate start = today.minusDays(Math.max(1, props.getForecast().getObservationBackfillDays()));
        Instant startInstant = TimeUtils.startOfDay(start, zone);
        Instant endInstant = TimeUtils.startOfDay(today.plusDays(1), zone);

        List<AdministrativeBoundary> provinces =
                boundaryRepository.findMetaByLevel(AdministrativeBoundary.LEVEL_PROVINCE);
        int written = 0;
        for (AdministrativeBoundary province : provinces) {
            GeoJsonPoint center = province.getCentroid();
            if (center == null) {
                continue;
            }
            try {
                List<OpenMeteoForecastClient.HourlyPoint> points = client.fetchArchive(
                        new OpenMeteoForecastClient.Location(province.getId(), center.getY(), center.getX()),
                        start, today);
                List<ObservedWeatherHistory> batch = new ArrayList<>();
                for (OpenMeteoForecastClient.HourlyPoint p : points) {
                    if (p.time().isBefore(startInstant) || !p.time().isBefore(endInstant) || isEmpty(p.metrics())) {
                        continue;
                    }
                    batch.add(ObservedWeatherHistory.builder()
                            .observedAt(p.time())
                            .meta(ObservedWeatherHistory.Meta.builder()
                                    .regionCode(province.getId())
                                    .granularity(ForecastSources.GRANULARITY_HOURLY)
                                    .sourceCode(ForecastSources.OPEN_METEO)
                                    .build())
                            .metrics(derivation.hourly(p.metrics()))
                            .metricsVersion(MetricsSchema.CURRENT_VERSION)
                            .build());
                }
                written += historyRepository.replaceHourly(province.getId(), batch);
            } catch (RuntimeException e) {
                log.warn("Nạp quan trắc cho {} lỗi: {}", province.getId(), e.getMessage());
            }
        }
        log.info("Nạp quan trắc: ghi {} giờ (thêm mới hoặc ghi đè) cho {} tỉnh", written, provinces.size());
        return written;
    }

    /** Mốc không có chỉ số cốt lõi nào (Archive trả null cho giờ chưa có số liệu). */
    private static boolean isEmpty(WeatherMetrics m) {
        return m == null || (m.temp() == null && m.humidity() == null && m.precipitation() == null
                && m.windSpeed() == null && m.pressure() == null);
    }
}
