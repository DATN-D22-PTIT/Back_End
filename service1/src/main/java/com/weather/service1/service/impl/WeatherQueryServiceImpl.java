package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.component.SpecialZones;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.dto.response.AllValuesResponse;
import com.weather.service1.dto.response.GridValuesResponse;
import com.weather.service1.dto.response.LayerConfigResponse;
import com.weather.service1.dto.response.LayerValuesResponse;
import com.weather.service1.mapper.WeatherSnapshotMapper;
import com.weather.service1.model.GridPoint;
import com.weather.service1.model.WeatherSnapshotEntry;
import com.weather.service1.service.GridService;
import com.weather.service1.service.LayerConfigService;
import com.weather.service1.service.WeatherQueryService;
import com.weather.service1.service.WeatherSnapshotService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Đọc thời tiết cho bản đồ (không bao giờ gọi Open-Meteo trong luồng request): cấp tỉnh từ region_weather_current,
 * cấp xã từ điểm lưới gần tâm xã nhất (weather_grid_data mới nhất), bản đồ nhiệt từ mọi điểm lưới. Khóa lớp hợp lệ lấy theo
 * {@link LayerConfigService}.
 */
@Service
@RequiredArgsConstructor
public class WeatherQueryServiceImpl implements WeatherQueryService {

    private final WeatherSnapshotService snapshots;
    private final UnitCatalog catalog;
    private final GridService grid;
    private final SpecialZones zones;
    private final LayerConfigService layers;
    private final AppProperties props;
    private final WeatherSnapshotMapper snapshotMapper;

    @Override
    public LayerValuesResponse layer(String layerKey, String level, String provinceCode) {
        String key = layerKey(layerKey);
        LayerConfigResponse layer = activeLayer(key);
        String lv = level == null || level.isBlank() ? "province" : level.trim().toLowerCase();
        List<LayerValuesResponse.LayerValue> values = new ArrayList<>();
        Instant newest = null;
        if (lv.equals("province")) {
            var snapshot = snapshots.regions().values();
            for (UnitCatalog.ProvinceInfo p : catalog.provinces()) {
                WeatherSnapshotEntry e = snapshot.get(p.code());
                if (e != null && e.metrics() != null) {
                    values.add(snapshotMapper.toLayerValue(p.code(), key, layer.metricField(), e.metrics(), p.lat(), p.lon()));
                    newest = max(newest, e.observedAt());
                }
            }
        } else if (lv.equals("commune")) {
            if (provinceCode == null || provinceCode.isBlank()) {
                throw AppException.badRequest("weather.province.required");
            }
            if (catalog.province(provinceCode).isEmpty()) {
                throw AppException.notFound("boundary.province.notFound", provinceCode);
            }
            var gridSnapshot = snapshots.grid().values();
            var regionSnapshot = snapshots.regions().values();
            for (UnitCatalog.CommuneInfo c : catalog.communesOf(provinceCode)) {
                WeatherSnapshotEntry e = grid.gridOf(c.code()).map(gridSnapshot::get).orElse(null);
                if (e == null && zones.byCommune(c.code()).isPresent()) {
                    e = regionSnapshot.get(c.code());
                }
                if (e != null && e.metrics() != null) {
                    values.add(snapshotMapper.toLayerValue(c.code(), key, layer.metricField(), e.metrics(), c.lat(), c.lon()));
                    newest = max(newest, e.observedAt());
                }
            }
        } else {
            throw AppException.badRequest("weather.level.invalid");
        }
        boolean stale = lv.equals("province") ? isStale(newest) : isGridStale(newest);
        return snapshotMapper.toLayerValues(key, layer, newest, stale, values);
    }

    @Override
    public GridValuesResponse grid(String layerKey) {
        String key = layerKey(layerKey);
        LayerConfigResponse layer = activeLayer(key);
        var gridSnapshot = snapshots.grid().values();
        List<GridValuesResponse.GridValue> points = new ArrayList<>();
        Instant newest = null;
        for (GridPoint p : grid.points()) {
            WeatherSnapshotEntry e = gridSnapshot.get(p.getId());
            if (e == null || e.metrics() == null) {
                continue;
            }
            GridValuesResponse.GridValue v = snapshotMapper.toGridValue(p, key, layer.metricField(), e.metrics());
            if (v.value() != null) {
                points.add(v);
                newest = max(newest, e.observedAt());
            }
        }
        return snapshotMapper.toGridValues(key, layer, newest, isGridStale(newest), points);
    }

    @Override
    public AllValuesResponse all(String level) {
        String lv = level == null || level.isBlank() ? "province" : level.trim().toLowerCase();
        if (!lv.equals("province")) {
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

    /** Dữ liệu lưới (cập nhật mỗi giờ) cũ hơn app.weather.grid-stale-after (hoặc chưa có) thì coi là stale. */
    private boolean isGridStale(Instant observedAt) {
        return olderThan(observedAt, props.getWeather().getGridStaleAfter());
    }

    private static boolean olderThan(Instant observedAt, Duration maxAge) {
        return observedAt == null || observedAt.isBefore(Instant.now().minus(maxAge));
    }

    private static String layerKey(String layerKey) {
        return layerKey == null ? "" : layerKey.trim().toLowerCase();
    }

    /** Chỉ lớp đang bật (DB, hoặc bộ mặc định khi DB chưa có / lỗi); khóa lạ hoặc lớp đang tắt -> 400. */
    private LayerConfigResponse activeLayer(String key) {
        return layers.layer(key).orElseThrow(() -> AppException.badRequest("weather.layer.invalid"));
    }

    private static Instant max(Instant a, Instant b) {
        if (a == null) {
            return b;
        }
        return b != null && b.isAfter(a) ? b : a;
    }
}
