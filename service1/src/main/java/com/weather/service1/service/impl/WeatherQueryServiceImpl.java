package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.component.SpecialZones;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.WeatherLayers;
import com.weather.service1.dto.response.AllValuesResponse;
import com.weather.service1.dto.response.GridValuesResponse;
import com.weather.service1.dto.response.LayerConfigResponse;
import com.weather.service1.dto.response.LayerValuesResponse;
import com.weather.service1.dto.response.WeatherTimesResponse;
import com.weather.service1.mapper.WeatherGridForecastMapper;
import com.weather.service1.mapper.WeatherSnapshotMapper;
import com.weather.service1.model.GridPoint;
import com.weather.service1.model.WeatherSnapshot;
import com.weather.service1.model.WeatherSnapshotEntry;
import com.weather.service1.repository.WeatherGridForecastRepository;
import com.weather.service1.service.GridService;
import com.weather.service1.service.LayerConfigService;
import com.weather.service1.service.WeatherQueryService;
import com.weather.service1.service.WeatherSnapshotService;
import com.weather.service1.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Đọc thời tiết cho bản đồ (không bao giờ gọi Open-Meteo trong luồng request): cấp tỉnh từ region_weather_current (lớp
 * {@link WeatherLayers#REALTIME} khi không có time) hoặc dự báo của điểm tỉnh, cấp xã từ điểm lưới gần tâm xã nhất, bản đồ
 * nhiệt từ mọi điểm lưới (giờ hiện tại hoặc giờ dự báo). Khóa lớp hợp lệ lấy theo {@link LayerConfigService}.
 */
@Service
@RequiredArgsConstructor
public class WeatherQueryServiceImpl implements WeatherQueryService {

    private static final String PROVINCE = "province";
    private static final String COMMUNE = "commune";

    private final WeatherSnapshotService snapshots;
    private final WeatherGridForecastRepository forecastRepository;
    private final UnitCatalog catalog;
    private final GridService grid;
    private final SpecialZones zones;
    private final LayerConfigService layers;
    private final AppProperties props;
    private final WeatherSnapshotMapper snapshotMapper;
    private final WeatherGridForecastMapper forecastMapper;

    @Override
    public LayerValuesResponse layer(String layerKey, String level, String provinceCode, String time) {
        LayerConfigResponse layer = activeLayer(layerKey);
        String key = layer.key();
        String lv = level == null || level.isBlank() ? PROVINCE : level.trim().toLowerCase();
        if (!lv.equals(PROVINCE) && !lv.equals(COMMUNE)) {
            throw AppException.badRequest("weather.level.invalid");
        }
        Instant hour = parseTime(time);
        Instant shown = hour == null ? currentHour() : hour;
        List<LayerValuesResponse.LayerValue> values = new ArrayList<>();
        Instant newest = null;
        boolean stale;
        if (lv.equals(PROVINCE)) {
            Map<String, WeatherSnapshotEntry> regions = snapshots.regions().values();
            boolean realtime = hour == null && WeatherLayers.REALTIME.contains(key);
            WeatherSnapshot forecast = realtime ? null : snapshots.forecast(shown);
            boolean fromForecast = forecast != null && !forecast.values().isEmpty();
            for (UnitCatalog.ProvinceInfo p : catalog.provinces()) {
                WeatherSnapshotEntry e = fromForecast ? forecast.values().get(p.code()) : null;
                if (e == null && hour == null) {
                    // Hiện tại: thiếu dự báo của điểm tỉnh thì dùng số liệu 15 phút (lớp có trường đó, vd. độ ẩm, gió giật).
                    e = regions.get(p.code());
                }
                if (e != null && e.metrics() != null) {
                    values.add(snapshotMapper.toLayerValue(p.code(), key, layer.metricField(), e.metrics(), p.lat(), p.lon()));
                    newest = max(newest, e.observedAt());
                }
            }
            stale = fromForecast ? isForecastStale(forecast.issuedAt()) : isStale(newest);
        } else {
            if (provinceCode == null || provinceCode.isBlank()) {
                throw AppException.badRequest("weather.province.required");
            }
            if (catalog.province(provinceCode).isEmpty()) {
                throw AppException.notFound("boundary.province.notFound", provinceCode);
            }
            WeatherSnapshot source = hour == null ? snapshots.grid() : snapshots.forecast(hour);
            Map<String, WeatherSnapshotEntry> gridValues = source.values();
            Map<String, WeatherSnapshotEntry> regionValues = hour == null ? snapshots.regions().values() : Map.of();
            for (UnitCatalog.CommuneInfo c : catalog.communesOf(provinceCode)) {
                WeatherSnapshotEntry e = grid.gridOf(c.code()).map(gridValues::get).orElse(null);
                if (e == null && zones.byCommune(c.code()).isPresent()) {
                    e = regionValues.get(c.code());
                }
                if (e != null && e.metrics() != null) {
                    values.add(snapshotMapper.toLayerValue(c.code(), key, layer.metricField(), e.metrics(), c.lat(), c.lon()));
                    newest = max(newest, e.observedAt());
                }
            }
            stale = hour == null ? isGridStale(newest) : isForecastStale(source.issuedAt());
        }
        return snapshotMapper.toLayerValues(key, layer, newest, shown, stale, values);
    }

    @Override
    public GridValuesResponse grid(String layerKey, String time) {
        LayerConfigResponse layer = activeLayer(layerKey);
        String key = layer.key();
        Instant hour = parseTime(time);
        WeatherSnapshot source = hour == null ? snapshots.grid() : snapshots.forecast(hour);
        Map<String, WeatherSnapshotEntry> gridValues = source.values();
        List<GridValuesResponse.GridValue> points = new ArrayList<>();
        Instant newest = null;
        for (GridPoint p : grid.points()) {
            WeatherSnapshotEntry e = gridValues.get(p.getId());
            if (e == null || e.metrics() == null) {
                continue;
            }
            GridValuesResponse.GridValue v = snapshotMapper.toGridValue(p, key, layer.metricField(), e.metrics());
            if (v.value() != null) {
                points.add(v);
                newest = max(newest, e.observedAt());
            }
        }
        boolean stale = hour == null ? isGridStale(newest) : isForecastStale(source.issuedAt());
        return snapshotMapper.toGridValues(key, layer, newest, hour == null ? currentHour() : hour, stale, points);
    }

    @Override
    public WeatherTimesResponse times() {
        Instant current = currentHour();
        Instant issuedAt = forecastRepository.findFirstByOrderByIssuedAtDesc()
                .map(WeatherGridForecastRepository.IssuedAtView::getIssuedAt).orElse(null);
        Instant last = forecastRepository.findFirstByOrderByTimeDesc()
                .map(WeatherGridForecastRepository.TimeView::getTime).orElse(null);
        List<Instant> times = new ArrayList<>();
        if (last != null) {
            Instant end = current.plus(Math.max(1, props.getWeather().getTimelineHours()) - 1L, ChronoUnit.HOURS);
            for (Instant t = current; !t.isAfter(last) && !t.isAfter(end); t = t.plus(1, ChronoUnit.HOURS)) {
                times.add(t);
            }
        }
        return forecastMapper.toTimes(issuedAt, current, times);
    }

    @Override
    public AllValuesResponse all(String level) {
        String lv = level == null || level.isBlank() ? PROVINCE : level.trim().toLowerCase();
        if (!lv.equals(PROVINCE)) {
            throw AppException.badRequest("weather.level.provinceOnly");
        }
        var snapshot = snapshots.regions().values();
        List<AllValuesResponse.CodeMetrics> values = new ArrayList<>();
        Instant newest = null;
        for (UnitCatalog.ProvinceInfo p : catalog.provinces()) {
            WeatherSnapshotEntry e = snapshot.get(p.code());
            if (e != null && e.metrics() != null) {
                values.add(snapshotMapper.toCodeMetrics(p.code(), e.metrics()));
                newest = max(newest, e.observedAt());
            }
        }
        return snapshotMapper.toAllValues(newest, isStale(newest), values);
    }

    @Override
    public Optional<WeatherSnapshotEntry> forUnit(String communeCode, String provinceCode) {
        if (communeCode != null) {
            if (zones.byCommune(communeCode).isPresent()) {
                WeatherSnapshotEntry e = snapshots.regions().values().get(communeCode);
                if (e != null) {
                    return Optional.of(e);
                }
            }
            Optional<WeatherSnapshotEntry> g = grid.gridOf(communeCode).map(id -> snapshots.grid().values().get(id));
            if (g.isPresent()) {
                return g;
            }
        }
        return provinceCode == null ? Optional.empty() : Optional.ofNullable(snapshots.regions().values().get(provinceCode));
    }

    @Override
    public boolean isStale(Instant observedAt) {
        return olderThan(observedAt, props.getWeather().getStaleAfter());
    }

    /** Dữ liệu lưới giờ hiện tại cũ hơn app.weather.grid-stale-after (hoặc chưa có) thì coi là stale. */
    private boolean isGridStale(Instant observedAt) {
        return olderThan(observedAt, props.getWeather().getGridStaleAfter());
    }

    /** Dự báo có lượt phát hành cũ hơn app.weather.forecast-stale-after (hoặc chưa có) thì coi là stale. */
    private boolean isForecastStale(Instant issuedAt) {
        return olderThan(issuedAt, props.getWeather().getForecastStaleAfter());
    }

    private static boolean olderThan(Instant observedAt, Duration maxAge) {
        return observedAt == null || observedAt.isBefore(Instant.now().minus(maxAge));
    }

    /** Tham số time -> đầu giờ (null khi không truyền); sai định dạng / ngoài khung dự báo -> 400. */
    private Instant parseTime(String time) {
        if (time == null || time.isBlank()) {
            return null;
        }
        AppProperties.Weather w = props.getWeather();
        Instant hour;
        try {
            hour = TimeUtils.parseHour(time, ZoneId.of(w.getTimezone()));
        } catch (DateTimeException e) {
            throw AppException.badRequest("weather.time.invalid");
        }
        Instant current = currentHour();
        Instant first = current.minus(w.getTimePastGrace());
        int hours = Math.max(1, w.getTimelineHours());
        Instant last = current.plus(hours - 1L, ChronoUnit.HOURS);
        if (hour.isBefore(first) || hour.isAfter(last)) {
            throw AppException.badRequest("weather.time.outOfRange", hours);
        }
        return hour;
    }

    private static Instant currentHour() {
        return Instant.now().truncatedTo(ChronoUnit.HOURS);
    }

    /** Chỉ lớp đang bật (DB, hoặc bộ mặc định khi DB chưa có / lỗi); khóa lạ hoặc lớp đang tắt -> 400. */
    private LayerConfigResponse activeLayer(String layerKey) {
        String key = layerKey == null ? "" : layerKey.trim();
        return layers.layer(key).orElseThrow(() -> AppException.badRequest("weather.layer.invalid"));
    }

    private static Instant max(Instant a, Instant b) {
        if (a == null) {
            return b;
        }
        return b != null && b.isAfter(a) ? b : a;
    }
}
