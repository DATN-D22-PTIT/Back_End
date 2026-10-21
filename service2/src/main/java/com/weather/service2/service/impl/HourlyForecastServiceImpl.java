package com.weather.service2.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service2.component.ForecastRefreshPolicy;
import com.weather.service2.config.AppProperties;
import com.weather.service2.dto.response.ForecastMeta;
import com.weather.service2.dto.response.HourlyForecastResponse;
import com.weather.service2.exception.ForecastUpstreamException;
import com.weather.service2.mapper.ForecastMapper;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.HourlyForecastSnapshot;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import com.weather.service2.service.ForecastIngestionService;
import com.weather.service2.service.ForecastSnapshotService;
import com.weather.service2.service.HourlyForecastService;
import com.weather.service2.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** UC2.3. */
@Slf4j
@Service
@RequiredArgsConstructor
public class HourlyForecastServiceImpl implements HourlyForecastService {

    private final AdministrativeBoundaryRepository boundaryRepository;
    private final ForecastIngestionService ingestion;
    private final ForecastSnapshotService snapshots;
    private final ForecastMapper mapper;
    private final ForecastRefreshPolicy refreshPolicy;
    private final AppProperties props;

    @Override
    public HourlyForecastResponse hourly(String locationId, String date, Integer hours) {
        if (locationId == null || locationId.isBlank()) {
            throw AppException.badRequest("forecast.location.required");
        }
        int maxHours = props.getForecast().getMaxHours();
        int requested = hours == null ? props.getForecast().getDefaultHours() : hours;
        if (requested < 1 || requested > maxHours) {
            throw AppException.badRequest("forecast.hours.invalid", maxHours);
        }
        AdministrativeBoundary boundary = boundaryRepository.findDetailById(locationId)
                .orElseThrow(() -> AppException.notFound("forecast.location.notFound", locationId));
        ZoneId zone = TimeUtils.zone(props.getForecast().getTimezone());
        boolean upstreamFailed = ensureFresh(locationId, boundary.getCentroid());
        HourlyForecastSnapshot snapshot = snapshots.hourly(locationId);

        Instant now = Instant.now();
        Instant currentHour = now.truncatedTo(ChronoUnit.HOURS);
        LocalDate today = TimeUtils.date(now, zone);

        LocalDate requestedDate = parseDate(date);
        List<HourlyForecastSnapshot.Entry> selected;
        if (requestedDate == null || requestedDate.equals(today)) {
            selected = snapshot.items().stream()
                    .filter(e -> e.time() != null && !e.time().isBefore(currentHour))
                    .limit(requested)
                    .toList();
        } else {
            selected = windowOfDay(snapshot, requestedDate, zone);
            if (selected.isEmpty()) {
                validateWithinRange(snapshot, requestedDate, zone);
            }
        }

        List<String> warnings = new ArrayList<>();
        if (selected.isEmpty()) {
            warnings.add("NO_DATA");
        }
        boolean stale = upstreamFailed && !snapshot.items().isEmpty() || isStale(locationId, snapshot, now);
        ForecastMeta meta = new ForecastMeta(requested, selected.size(), null, null, warnings, stale ? true : null);
        return mapper.toHourly(snapshot, selected, currentHour, zone, meta);
    }

    /**
     * Nạp dự báo nếu cần; trả true nếu KHÔNG làm mới được (nguồn lỗi, hoặc vùng thiếu centroid: không gọi Open-Meteo với toạ độ
     * giả (0, 0), chỉ dùng dữ liệu đã có - không có thì response rỗng kèm cảnh báo NO_DATA).
     */
    private boolean ensureFresh(String regionCode, GeoJsonPoint center) {
        if (center == null) {
            log.warn("Vùng {} không có centroid, bỏ qua nạp dự báo Open-Meteo", regionCode);
            return true;
        }
        try {
            ingestion.ensureFresh(regionCode, center.getY(), center.getX());
            return false;
        } catch (ForecastUpstreamException e) {
            log.warn("Không nạp được dự báo Open-Meteo cho {}: {}", regionCode, e.getMessage());
            return true;
        }
    }

    private List<HourlyForecastSnapshot.Entry> windowOfDay(HourlyForecastSnapshot snapshot, LocalDate date, ZoneId zone) {
        Instant from = TimeUtils.startOfDay(date, zone);
        Instant to = TimeUtils.startOfDay(date.plusDays(1), zone);
        return snapshot.items().stream()
                .filter(e -> e.time() != null && !e.time().isBefore(from) && e.time().isBefore(to))
                .toList();
    }

    private void validateWithinRange(HourlyForecastSnapshot snapshot, LocalDate date, ZoneId zone) {
        if (snapshot.items().isEmpty()) {
            return;
        }
        LocalDate min = snapshot.items().get(0).time() == null ? date : TimeUtils.date(snapshot.items().get(0).time(), zone);
        LocalDate max = date;
        for (HourlyForecastSnapshot.Entry e : snapshot.items()) {
            if (e.time() != null) {
                LocalDate d = TimeUtils.date(e.time(), zone);
                if (d.isBefore(min)) {
                    min = d;
                }
                if (d.isAfter(max)) {
                    max = d;
                }
            }
        }
        if (date.isBefore(min) || date.isAfter(max)) {
            throw AppException.badRequest("forecast.date.outOfRange", min, max);
        }
    }

    private boolean isStale(String locationId, HourlyForecastSnapshot snapshot, Instant now) {
        return snapshot.generatedAt() != null
                && snapshot.generatedAt().isBefore(now.minus(refreshPolicy.staleAfter(locationId)));
    }

    private static LocalDate parseDate(String date) {
        if (date == null || date.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(date);
        } catch (DateTimeParseException e) {
            throw AppException.badRequest("forecast.date.invalid");
        }
    }
}
