package com.weather.service2.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service2.component.DailyConditionReducer;
import com.weather.service2.config.AppProperties;
import com.weather.service2.dto.response.DailyForecastResponse;
import com.weather.service2.dto.response.ForecastMeta;
import com.weather.service2.exception.ForecastUpstreamException;
import com.weather.service2.mapper.ForecastMapper;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.DailyForecastSnapshot;
import com.weather.service2.model.DailyMetrics;
import com.weather.service2.model.HourlyForecastSnapshot;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import com.weather.service2.service.DailyForecastService;
import com.weather.service2.service.ForecastIngestionService;
import com.weather.service2.service.ForecastSnapshotService;
import com.weather.service2.util.TimeUtils;
import com.weather.service2.util.WindVector;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** UC2.4. */
@Slf4j
@Service
@RequiredArgsConstructor
public class DailyForecastServiceImpl implements DailyForecastService {

    private final AdministrativeBoundaryRepository boundaryRepository;
    private final ForecastIngestionService ingestion;
    private final ForecastSnapshotService snapshots;
    private final DailyConditionReducer conditionReducer;
    private final ForecastMapper mapper;
    private final AppProperties props;

    @Override
    public DailyForecastResponse daily(String locationId, Integer days) {
        if (locationId == null || locationId.isBlank()) {
            throw AppException.badRequest("forecast.location.required");
        }
        int requested = days == null ? props.getForecast().getDefaultDays() : days;
        if (!props.getForecast().getDaysOptions().contains(requested)) {
            throw AppException.badRequest("forecast.days.invalid");
        }
        AdministrativeBoundary boundary = boundaryRepository.findDetailById(locationId)
                .orElseThrow(() -> AppException.notFound("forecast.location.notFound", locationId));
        GeoJsonPoint center = boundary.getCentroid();
        double lat = center == null ? 0 : center.getY();
        double lon = center == null ? 0 : center.getX();

        ZoneId zone = TimeUtils.zone(props.getForecast().getTimezone());
        boolean upstreamFailed = ensureFresh(locationId, lat, lon);
        DailyForecastSnapshot daily = snapshots.daily(locationId);
        HourlyForecastSnapshot hourly = snapshots.hourly(locationId);

        LocalDate today = TimeUtils.date(Instant.now(), zone);
        List<DailyForecastSnapshot.Entry> available = daily.items().stream()
                .filter(e -> e.date() != null && !LocalDate.parse(e.date()).isBefore(today))
                .toList();
        int availableDays = Math.min(available.size(), requested);

        List<DailyForecastResponse.DailyItem> items = new ArrayList<>();
        for (DailyForecastSnapshot.Entry e : available.subList(0, availableDays)) {
            LocalDate date = LocalDate.parse(e.date());
            DailyMetrics m = e.metrics();
            Integer conditionCode = representativeCondition(hourly, date, zone, m);
            Double dominantWind = dominantWind(hourly, date, zone, m);
            items.add(new DailyForecastResponse.DailyItem(
                    e.date(),
                    mapper.condition(conditionCode),
                    m == null ? null : m.tempMax(),
                    m == null ? null : m.tempMin(),
                    m == null ? null : m.precipitationProbability(),
                    m == null ? null : m.humidityAvg(),
                    m == null ? null : m.windSpeedAvg(),
                    dominantWind,
                    m == null ? null : m.confidence()));
        }

        List<String> warnings = new ArrayList<>();
        if (items.isEmpty()) {
            warnings.add("NO_DATA");
        } else if (availableDays < requested) {
            warnings.add("FORECAST_RANGE_LIMITED");
        }
        boolean stale = (upstreamFailed && !daily.items().isEmpty()) || isStale(daily, Instant.now());
        ForecastMeta meta = new ForecastMeta(null, null, requested, availableDays, warnings, stale ? true : null);
        return mapper.toDaily(daily, items, zone, meta);
    }

    private boolean ensureFresh(String regionCode, double lat, double lon) {
        try {
            ingestion.ensureFresh(regionCode, lat, lon);
            return false;
        } catch (ForecastUpstreamException e) {
            log.warn("Không nạp được dự báo Open-Meteo cho {}: {}", regionCode, e.getMessage());
            return true;
        }
    }

    /** Trạng thái đại diện: mốc giờ 06-18 (theo BA); thiếu dữ liệu giờ thì dùng weatherCode của daily. */
    private Integer representativeCondition(HourlyForecastSnapshot hourly, LocalDate date, ZoneId zone, DailyMetrics m) {
        int start = props.getForecast().getConditionWindowStartHour();
        int end = props.getForecast().getConditionWindowEndHour();
        List<Integer> codes = new ArrayList<>();
        for (HourlyForecastSnapshot.Entry e : hourly.items()) {
            if (e.time() == null || e.metrics() == null || e.metrics().weatherCode() == null) {
                continue;
            }
            var zdt = e.time().atZone(zone);
            if (zdt.toLocalDate().equals(date) && zdt.getHour() >= start && zdt.getHour() <= end) {
                codes.add(e.metrics().weatherCode());
            }
        }
        Integer representative = conditionReducer.representative(codes);
        return representative != null ? representative : (m == null ? null : m.weatherCode());
    }

    private Double dominantWind(HourlyForecastSnapshot hourly, LocalDate date, ZoneId zone, DailyMetrics m) {
        List<Double> directions = new ArrayList<>();
        for (HourlyForecastSnapshot.Entry e : hourly.items()) {
            if (e.time() == null || e.metrics() == null || e.metrics().windDirection() == null) {
                continue;
            }
            if (e.time().atZone(zone).toLocalDate().equals(date)) {
                directions.add(e.metrics().windDirection());
            }
        }
        Double vector = WindVector.averageDirection(directions);
        return vector != null ? vector : (m == null ? null : m.windDirectionDominant());
    }

    private boolean isStale(DailyForecastSnapshot snapshot, Instant now) {
        return snapshot.generatedAt() != null
                && snapshot.generatedAt().isBefore(now.minus(props.getForecast().getStaleAfter()));
    }
}
