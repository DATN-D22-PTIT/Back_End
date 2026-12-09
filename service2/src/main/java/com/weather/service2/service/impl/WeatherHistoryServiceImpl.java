package com.weather.service2.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service2.component.DailyConditionReducer;
import com.weather.service2.component.MetricsDerivation;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.ForecastSources;
import com.weather.service2.constant.MetricsSchema;
import com.weather.service2.dto.response.DailyForecastResponse;
import com.weather.service2.dto.response.ForecastMeta;
import com.weather.service2.dto.response.HourlyForecastResponse;
import com.weather.service2.mapper.ForecastMapper;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.DailyForecastSnapshot;
import com.weather.service2.model.HourlyForecastSnapshot;
import com.weather.service2.model.ObservedWeatherHistory;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import com.weather.service2.repository.ObservedWeatherHistoryRepository;
import com.weather.service2.service.WeatherHistoryService;
import com.weather.service2.util.TimeUtils;
import com.weather.service2.util.WindVector;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lịch sử thời tiết từ quan trắc (không gọi nguồn ngoài, không tốn hạn mức Open-Meteo). */
@Service
@RequiredArgsConstructor
public class WeatherHistoryServiceImpl implements WeatherHistoryService {

    static final String WARN_NO_DATA = "NO_DATA";
    static final String WARN_PARTIAL = "HISTORY_PARTIAL";
    static final String WARN_PARENT = "PARENT_REGION_OBSERVATION";

    private final AdministrativeBoundaryRepository boundaryRepository;
    private final ObservedWeatherHistoryRepository historyRepository;
    private final MetricsDerivation derivation;
    private final DailyConditionReducer conditionReducer;
    private final ForecastMapper mapper;
    private final AppProperties props;

    @Override
    public HourlyForecastResponse hourly(String locationId, String from, String to) {
        AppProperties.Forecast cfg = props.getForecast();
        ZoneId zone = TimeUtils.zone(cfg.getTimezone());
        AdministrativeBoundary boundary = boundary(locationId);
        Range range = range(from, to, 1, cfg.getHistoryHourlyMaxDays(), zone);
        Observed observed = observed(boundary, range, zone);

        List<HourlyForecastSnapshot.Entry> entries = observed.rows().stream()
                .map(r -> new HourlyForecastSnapshot.Entry(r.getObservedAt(), comparable(r)))
                .toList();
        HourlyForecastSnapshot snapshot = new HourlyForecastSnapshot(locationId, zone.getId(), null,
                ForecastSources.OPEN_METEO_ARCHIVE, entries, MetricsSchema.CURRENT_VERSION);
        ForecastMeta meta = ForecastMeta.hours(range.days() * 24, entries.size(), warnings(entries.isEmpty(),
                entries.size() < range.days() * 24, observed.fromParent()));
        return mapper.toHourly(snapshot, entries, null, zone, meta);
    }

    @Override
    public DailyForecastResponse daily(String locationId, String from, String to) {
        AppProperties.Forecast cfg = props.getForecast();
        ZoneId zone = TimeUtils.zone(cfg.getTimezone());
        AdministrativeBoundary boundary = boundary(locationId);
        Range range = range(from, to, cfg.getHistoryDefaultDays(), cfg.getHistoryMaxDays(), zone);
        Observed observed = observed(boundary, range, zone);

        Map<LocalDate, List<WeatherMetrics>> byDay = new LinkedHashMap<>();
        for (ObservedWeatherHistory row : observed.rows()) {
            byDay.computeIfAbsent(TimeUtils.date(row.getObservedAt(), zone), d -> new ArrayList<>()).add(comparable(row));
        }
        List<DailyForecastSnapshot.Entry> entries = new ArrayList<>();
        List<DailyForecastResponse.DailyItem> items = new ArrayList<>();
        for (Map.Entry<LocalDate, List<WeatherMetrics>> day : byDay.entrySet()) {
            List<WeatherMetrics> hours = day.getValue();
            Integer condition = representativeCondition(observed.rows(), day.getKey(), zone);
            DailyForecastSnapshot.Entry entry = new DailyForecastSnapshot.Entry(day.getKey().toString(),
                    derivation.observedDaily(day.getKey(), zone, hours, condition));
            entries.add(entry);
            items.add(mapper.toDailyItem(entry, condition,
                    WindVector.averageDirection(hours.stream().map(WeatherMetrics::windDirection).toList()), zone,
                    boundary.getCentroid()));
        }
        ForecastMeta meta = ForecastMeta.days(range.days(), items.size(),
                warnings(items.isEmpty(), items.size() < range.days(), observed.fromParent()), false);
        return mapper.toDaily(new DailyForecastSnapshot(locationId, null, ForecastSources.OPEN_METEO_ARCHIVE, entries),
                items, zone, meta);
    }

    private AdministrativeBoundary boundary(String locationId) {
        if (locationId == null || locationId.isBlank()) {
            throw AppException.badRequest("forecast.location.required");
        }
        return boundaryRepository.findDetailById(locationId)
                .orElseThrow(() -> AppException.notFound("forecast.location.notFound", locationId));
    }

    /**
     * Khoảng ngày [from, to]. Thiếu cả hai: {@code defaultDays} ngày kết thúc hôm qua; chỉ có một đầu: lấy {@code defaultDays}
     * ngày tính từ đầu đó (không vượt hôm nay).
     */
    private Range range(String fromText, String toText, int defaultDays, int maxDays, ZoneId zone) {
        LocalDate today = TimeUtils.date(Instant.now(), zone);
        LocalDate from = parse(fromText);
        LocalDate to = parse(toText);
        int span = Math.max(1, defaultDays) - 1;
        if (from == null && to == null) {
            to = today.minusDays(1);
            from = to.minusDays(span);
        } else if (from == null) {
            from = to.minusDays(span);
        } else if (to == null) {
            to = from.plusDays(span).isAfter(today) ? today : from.plusDays(span);
        }
        if (from.isAfter(to) || to.isAfter(today)) {
            throw AppException.badRequest("forecast.history.range.invalid");
        }
        int days = (int) ChronoUnit.DAYS.between(from, to) + 1;
        if (days > maxDays) {
            throw AppException.badRequest("forecast.history.range.tooLarge", maxDays);
        }
        return new Range(from, to, days);
    }

    private static LocalDate parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            throw AppException.badRequest("forecast.date.invalid");
        }
    }

    /** Quan trắc giờ của vùng; không có (xã / phường) thì lùi về tỉnh cha như đối chiếu hôm qua. */
    private Observed observed(AdministrativeBoundary boundary, Range range, ZoneId zone) {
        Instant start = TimeUtils.startOfDay(range.from(), zone);
        Instant end = TimeUtils.startOfDay(range.to().plusDays(1), zone);
        List<ObservedWeatherHistory> rows = historyRepository.findHourly(boundary.getId(), start, end);
        String parent = boundary.getParentCode();
        if (rows.isEmpty() && parent != null && !parent.isBlank()) {
            return new Observed(historyRepository.findHourly(parent, start, end), true);
        }
        return new Observed(rows, false);
    }

    /** Bản ghi phiên bản bộ chỉ số cũ: {@code pressure} là áp suất mặt đất, bỏ để không lẫn với áp suất mực biển. */
    private static WeatherMetrics comparable(ObservedWeatherHistory row) {
        WeatherMetrics m = row.getMetrics() == null ? WeatherMetrics.builder().build() : row.getMetrics();
        return MetricsSchema.isCurrent(row.getMetricsVersion()) ? m : m.toBuilder().pressure(null).build();
    }

    /** Trạng thái đại diện của ngày: các mốc giờ trong cửa sổ condition-window (như dự báo ngày). */
    private Integer representativeCondition(List<ObservedWeatherHistory> rows, LocalDate date, ZoneId zone) {
        int start = props.getForecast().getConditionWindowStartHour();
        int end = props.getForecast().getConditionWindowEndHour();
        List<Integer> codes = new ArrayList<>();
        for (ObservedWeatherHistory row : rows) {
            if (row.getMetrics() == null || row.getMetrics().weatherCode() == null) {
                continue;
            }
            var local = row.getObservedAt().atZone(zone);
            if (local.toLocalDate().equals(date) && local.getHour() >= start && local.getHour() <= end) {
                codes.add(row.getMetrics().weatherCode());
            }
        }
        return conditionReducer.representative(codes);
    }

    private static List<String> warnings(boolean empty, boolean partial, boolean fromParent) {
        List<String> out = new ArrayList<>();
        if (empty) {
            out.add(WARN_NO_DATA);
        } else if (partial) {
            out.add(WARN_PARTIAL);
        }
        if (fromParent && !empty) {
            out.add(WARN_PARENT);
        }
        return out;
    }

    private record Range(LocalDate from, LocalDate to, int days) {
    }

    private record Observed(List<ObservedWeatherHistory> rows, boolean fromParent) {
    }
}
