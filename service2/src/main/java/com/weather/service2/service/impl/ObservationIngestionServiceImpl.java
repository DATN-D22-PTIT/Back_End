package com.weather.service2.service.impl;

import com.weather.service2.client.OpenMeteoForecastClient;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.ObservedWeatherHistory;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Nạp quan trắc từ Open-Meteo Archive cho từng tỉnh (tâm tỉnh), ghi vào observed_weather_history, bỏ qua mốc đã có.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ObservationIngestionServiceImpl implements ObservationIngestionService {

    private final OpenMeteoForecastClient client;
    private final AdministrativeBoundaryRepository boundaryRepository;
    private final ObservedWeatherHistoryRepository historyRepository;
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
        int inserted = 0;
        for (AdministrativeBoundary province : provinces) {
            GeoJsonPoint center = province.getCentroid();
            if (center == null) {
                continue;
            }
            try {
                List<OpenMeteoForecastClient.HourlyPoint> points = client.fetchArchive(
                        new OpenMeteoForecastClient.Location(province.getId(), center.getY(), center.getX()),
                        start, today);
                Set<Instant> existing = new HashSet<>();
                for (ObservedWeatherHistory h : historyRepository.findHourly(province.getId(), startInstant, endInstant)) {
                    existing.add(h.getObservedAt());
                }
                List<ObservedWeatherHistory> batch = new ArrayList<>();
                for (OpenMeteoForecastClient.HourlyPoint p : points) {
                    if (p.time().isBefore(startInstant) || !p.time().isBefore(endInstant) || existing.contains(p.time())) {
                        continue;
                    }
                    batch.add(ObservedWeatherHistory.builder()
                            .observedAt(p.time())
                            .meta(ObservedWeatherHistory.Meta.builder()
                                    .regionCode(province.getId())
                                    .granularity(ForecastSources.GRANULARITY_HOURLY)
                                    .sourceCode(ForecastSources.OPEN_METEO)
                                    .build())
                            .metrics(p.metrics())
                            .build());
                }
                historyRepository.insertAll(batch);
                inserted += batch.size();
            } catch (RuntimeException e) {
                log.warn("Nạp quan trắc cho {} lỗi: {}", province.getId(), e.getMessage());
            }
        }
        log.info("Nạp quan trắc: thêm {} bản ghi cho {} tỉnh", inserted, provinces.size());
        return inserted;
    }
}
