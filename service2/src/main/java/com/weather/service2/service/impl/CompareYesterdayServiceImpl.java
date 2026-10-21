package com.weather.service2.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service2.cache.GeoCache;
import com.weather.service2.config.AppProperties;
import com.weather.service2.constant.CacheNames;
import com.weather.service2.constant.ComparisonMetrics;
import com.weather.service2.constant.MetricsSchema;
import com.weather.service2.dto.response.CompareYesterdayResponse;
import com.weather.service2.dto.response.ForecastMeta;
import com.weather.service2.mapper.ForecastMapper;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.CompareSnapshot;
import com.weather.service2.model.HourlyForecastSnapshot;
import com.weather.service2.model.ObservedWeatherHistory;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import com.weather.service2.repository.ObservedWeatherHistoryRepository;
import com.weather.service2.service.CompareYesterdayService;
import com.weather.service2.service.ForecastIngestionService;
import com.weather.service2.service.ForecastSnapshotService;
import com.weather.service2.constant.Trends;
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
import java.util.Optional;
import java.util.function.Function;

/**
 * UC2.5: quan trắc hôm qua (observed_weather_history) so với dự báo giờ hôm nay. Áp suất là áp suất mực biển ở cả hai phía;
 * bản ghi phiên bản bộ chỉ số cũ (áp suất mặt đất) không được dùng cho PRESSURE_AVG.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CompareYesterdayServiceImpl implements CompareYesterdayService {

    private final AdministrativeBoundaryRepository boundaryRepository;
    private final ObservedWeatherHistoryRepository historyRepository;
    private final ForecastIngestionService ingestion;
    private final ForecastSnapshotService snapshots;
    private final ForecastMapper mapper;
    private final GeoCache cache;
    private final AppProperties props;

    @Override
    public CompareYesterdayResponse compare(String locationId) {
        if (locationId == null || locationId.isBlank()) {
            throw AppException.badRequest("forecast.location.required");
        }
        AdministrativeBoundary boundary = boundaryRepository.findDetailById(locationId)
                .orElseThrow(() -> AppException.notFound("forecast.location.notFound", locationId));
        ZoneId zone = TimeUtils.zone(props.getForecast().getTimezone());
        LocalDate today = TimeUtils.date(Instant.now(), zone);
        LocalDate yesterday = today.minusDays(1);

        String key = CacheNames.SNAPSHOT_KEY_PREFIX + "c:" + locationId + ':' + today;
        // Chỉ ghi cache khi dựng mới: ghi lại lúc trúng cache sẽ kéo dài TTL mãi (ảnh chụp không bao giờ hết hạn).
        Optional<CompareSnapshot> cached = cache.getJson(CacheNames.COMPARE, key, CompareSnapshot.class);
        CompareSnapshot snapshot;
        if (cached.isPresent()) {
            snapshot = cached.get();
        } else {
            snapshot = build(boundary, locationId, today, yesterday, zone);
            cache.putJson(CacheNames.COMPARE, key, snapshot, props.getForecast().getCompareCacheTtl());
        }

        ForecastMeta meta = new ForecastMeta(null, null, null, null,
                snapshot.available() ? List.of() : List.of("NO_COMPARISON_DATA"), null);
        return mapper.toCompare(snapshot, meta);
    }

    private CompareSnapshot build(AdministrativeBoundary boundary, String locationId,
                                  LocalDate today, LocalDate yesterday, ZoneId zone) {
        // Nạp dự báo hôm nay (bỏ qua lỗi nguồn: vẫn có thể dùng dữ liệu đã có). Vùng thiếu centroid: không gọi Open-Meteo với
        // toạ độ giả (0, 0), chỉ dùng dữ liệu đã có (không có thì available = false, cảnh báo NO_COMPARISON_DATA).
        GeoJsonPoint center = boundary.getCentroid();
        if (center == null) {
            log.warn("Vùng {} không có centroid, bỏ qua nạp dự báo Open-Meteo khi đối chiếu", locationId);
        } else {
            try {
                ingestion.ensureFresh(locationId, center.getY(), center.getX());
            } catch (RuntimeException e) {
                log.warn("Không nạp được dự báo cho {} khi đối chiếu: {}", locationId, e.getMessage());
            }
        }

        List<ObservedWeatherHistory> yObserved = observedFor(locationId, boundary, yesterday, today);
        HourlyForecastSnapshot forecast = snapshots.hourly(locationId);
        List<HourlyForecastSnapshot.Entry> todayForecast = forecastOfDay(forecast, today, zone);
        boolean observedToday = !observedFor(locationId, boundary, today, today.plusDays(1)).isEmpty();

        List<WeatherMetrics> yMetrics = yObserved.stream().map(ObservedWeatherHistory::getMetrics).filter(m -> m != null).toList();
        List<WeatherMetrics> tMetrics = todayForecast.stream().map(HourlyForecastSnapshot.Entry::metrics).filter(m -> m != null).toList();
        // Áp suất chỉ so khi cả hai phía là áp suất mực biển (phiên bản bộ chỉ số hiện hành); bản phiên bản 1 là áp suất
        // mặt đất (vùng núi thấp hơn hàng trăm hPa) nên bị bỏ khỏi chỉ số PRESSURE_AVG.
        List<WeatherMetrics> yPressure = yObserved.stream()
                .filter(h -> h.getMetrics() != null && MetricsSchema.isCurrent(h.getMetricsVersion()))
                .map(ObservedWeatherHistory::getMetrics).toList();
        List<WeatherMetrics> tPressure = MetricsSchema.isCurrent(forecast.metricsVersion()) ? tMetrics : List.of();

        boolean available = !yMetrics.isEmpty() && !tMetrics.isEmpty();
        String basis = observedToday ? "MIXED" : "FORECAST";
        List<CompareSnapshot.Metric> metrics = available
                ? buildMetrics(yMetrics, tMetrics, yPressure, tPressure)
                : List.of();
        return new CompareSnapshot(locationId, yesterday.toString(), today.toString(), basis, available, null, metrics);
    }

    /** Quan trắc hôm qua: ưu tiên đúng vùng, thiếu thì lùi về tỉnh cha (trạm gần nhất). */
    private List<ObservedWeatherHistory> observedFor(String regionCode, AdministrativeBoundary boundary,
                                                     LocalDate from, LocalDate to) {
        ZoneId zone = TimeUtils.zone(props.getForecast().getTimezone());
        Instant start = TimeUtils.startOfDay(from, zone);
        Instant end = TimeUtils.startOfDay(to, zone);
        List<ObservedWeatherHistory> rows = historyRepository.findHourly(regionCode, start, end);
        if (!rows.isEmpty() || boundary.getParentCode() == null || boundary.getParentCode().isBlank()) {
            return rows;
        }
        return historyRepository.findHourly(boundary.getParentCode(), start, end);
    }

    private List<HourlyForecastSnapshot.Entry> forecastOfDay(HourlyForecastSnapshot snapshot, LocalDate date, ZoneId zone) {
        Instant from = TimeUtils.startOfDay(date, zone);
        Instant to = TimeUtils.startOfDay(date.plusDays(1), zone);
        return snapshot.items().stream()
                .filter(e -> e.time() != null && !e.time().isBefore(from) && e.time().isBefore(to))
                .toList();
    }

    private List<CompareSnapshot.Metric> buildMetrics(List<WeatherMetrics> y, List<WeatherMetrics> t,
                                                      List<WeatherMetrics> yPressure, List<WeatherMetrics> tPressure) {
        AppProperties.Trend eps = props.getForecast().getTrend();
        List<CompareSnapshot.Metric> out = new ArrayList<>();
        add(out, ComparisonMetrics.TEMP_AVG, "°C", y, t, WeatherMetrics::temp, MetricAgg.AVG, eps.getTempEpsilon());
        add(out, ComparisonMetrics.TEMP_MAX, "°C", y, t, WeatherMetrics::temp, MetricAgg.MAX, eps.getTempEpsilon());
        add(out, ComparisonMetrics.TEMP_MIN, "°C", y, t, WeatherMetrics::temp, MetricAgg.MIN, eps.getTempEpsilon());
        add(out, ComparisonMetrics.HUMIDITY_AVG, "%", y, t, WeatherMetrics::humidity, MetricAgg.AVG, eps.getHumidityEpsilon());
        add(out, ComparisonMetrics.PRECIP_TOTAL, "mm", y, t, WeatherMetrics::precipitation, MetricAgg.SUM, eps.getPrecipEpsilon());
        add(out, ComparisonMetrics.WIND_SPEED_AVG, "m/s", y, t, WeatherMetrics::windSpeed, MetricAgg.AVG, eps.getWindEpsilon());
        add(out, ComparisonMetrics.PRESSURE_AVG, "hPa", yPressure, tPressure, WeatherMetrics::pressure, MetricAgg.AVG,
                eps.getPressureEpsilon());
        return out;
    }

    private void add(List<CompareSnapshot.Metric> out, String metric, String unit,
                     List<WeatherMetrics> y, List<WeatherMetrics> t,
                     Function<WeatherMetrics, Double> field, MetricAgg agg, double epsilon) {
        Double yv = agg.apply(y, field);
        Double tv = agg.apply(t, field);
        Double delta = (yv == null || tv == null) ? null : round(tv - yv, 2);
        String trend = delta == null ? null : trend(delta, epsilon);
        out.add(new CompareSnapshot.Metric(metric, unit, round(yv, 2), round(tv, 2), delta, trend));
    }

    private static String trend(double delta, double epsilon) {
        if (Math.abs(delta) < epsilon) {
            return Trends.FLAT;
        }
        return delta > 0 ? Trends.UP : Trends.DOWN;
    }

    private static Double round(Double v, int decimals) {
        if (v == null) {
            return null;
        }
        double f = Math.pow(10, decimals);
        return Math.round(v * f) / f;
    }

    private enum MetricAgg {
        AVG, MAX, MIN, SUM;

        Double apply(List<WeatherMetrics> list, Function<WeatherMetrics, Double> field) {
            Double acc = null;
            double sum = 0;
            int n = 0;
            for (WeatherMetrics m : list) {
                Double v = field.apply(m);
                if (v == null) {
                    continue;
                }
                n++;
                sum += v;
                acc = switch (this) {
                    case AVG, SUM -> sum;
                    case MAX -> acc == null ? v : Math.max(acc, v);
                    case MIN -> acc == null ? v : Math.min(acc, v);
                };
            }
            if (n == 0) {
                return null;
            }
            return this == MetricAgg.AVG ? sum / n : acc;
        }
    }
}
