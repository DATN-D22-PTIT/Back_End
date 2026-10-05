package com.weather.service2.mapper;

import com.weather.service2.component.ConditionCatalog;
import com.weather.service2.dto.response.CompareYesterdayResponse;
import com.weather.service2.dto.response.ConditionRef;
import com.weather.service2.dto.response.DailyForecastResponse;
import com.weather.service2.dto.response.ForecastMeta;
import com.weather.service2.dto.response.HourlyForecastResponse;
import com.weather.service2.model.CompareSnapshot;
import com.weather.service2.model.DailyForecastSnapshot;
import com.weather.service2.model.HourlyForecastSnapshot;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** Chuyển ảnh chụp dự báo (cache) sang DTO response, dịch trạng thái thời tiết theo Accept-Language. */
@Component
@RequiredArgsConstructor
public class ForecastMapper {

    private final ConditionCatalog conditions;

    public HourlyForecastResponse toHourly(HourlyForecastSnapshot snap, List<HourlyForecastSnapshot.Entry> entries,
                                           Instant currentHour, ZoneId zone, ForecastMeta meta) {
        List<HourlyForecastResponse.HourlyItem> items = new ArrayList<>(entries.size());
        for (HourlyForecastSnapshot.Entry e : entries) {
            WeatherMetrics m = e.metrics();
            items.add(new HourlyForecastResponse.HourlyItem(
                    TimeUtils.iso(e.time(), zone),
                    m == null ? null : m.temp(),
                    m == null ? null : m.feelsLike(),
                    m == null ? null : m.humidity(),
                    m == null ? null : m.precipitation(),
                    m == null ? null : m.precipitationProbability(),
                    m == null ? null : m.cloudCover(),
                    m == null ? null : m.windSpeed(),
                    m == null ? null : m.windDirection(),
                    m == null ? null : m.pressure(),
                    m == null ? null : m.uvIndex(),
                    m == null ? null : m.visibility(),
                    conditions.resolve(m == null ? null : m.weatherCode()),
                    e.time() != null && e.time().equals(currentHour),
                    m == null ? null : m.isDay()));
        }
        return new HourlyForecastResponse(snap.locationId(), snap.timezone(),
                TimeUtils.iso(snap.generatedAt(), zone), null, snap.source(), items, meta);
    }

    public DailyForecastResponse toDaily(DailyForecastSnapshot snap, List<DailyForecastResponse.DailyItem> items,
                                         ZoneId zone, ForecastMeta meta) {
        return new DailyForecastResponse(snap.locationId(), TimeUtils.iso(snap.generatedAt(), zone),
                null, snap.source(), items, meta);
    }

    /** Trạng thái đã chuẩn hóa cho một mã WMO (dùng khi service tự dựng DailyItem). */
    public ConditionRef condition(Integer weatherCode) {
        return conditions.resolve(weatherCode);
    }

    public CompareYesterdayResponse toCompare(CompareSnapshot snap, ForecastMeta meta) {
        List<CompareYesterdayResponse.MetricComparison> metrics = snap.metrics() == null ? List.of()
                : snap.metrics().stream()
                .map(m -> new CompareYesterdayResponse.MetricComparison(m.metric(), m.unit(), m.yesterday(),
                        m.today(), m.delta(), m.trend()))
                .toList();
        return new CompareYesterdayResponse(snap.locationId(), snap.yesterdayDate(), snap.todayDate(),
                snap.todayBasis(), snap.available(), snap.stationDistanceKm(), metrics, meta);
    }
}
