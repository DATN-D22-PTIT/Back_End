package com.weather.service1.weather.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.weather.commons.exception.AppException;
import com.weather.service1.basemap.LayerConfigService;
import com.weather.service1.boundary.SpecialZones;
import com.weather.service1.boundary.UnitCatalog;
import com.weather.service1.common.GeoMath;
import com.weather.service1.common.Times;
import com.weather.service1.config.AppProperties;
import com.weather.service1.weather.client.WeatherMetrics;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Đọc thời tiết cho bản đồ (không bao giờ gọi Open-Meteo trong luồng request): cấp tỉnh từ region_weather_current,
 * cấp xã từ điểm lưới gần tâm xã nhất (weather_grid_data mới nhất).
 */
@Service
@RequiredArgsConstructor
public class WeatherQueryService {

    public static final String SOURCE_LABEL = "Open-Meteo";

    private final WeatherSnapshots snapshots;
    private final UnitCatalog catalog;
    private final GridService grid;
    private final SpecialZones zones;
    private final LayerConfigService layers;
    private final AppProperties props;

    public LayerValues layer(String layerKey, String level, String provinceCode) {
        String key = layerKey == null ? "" : layerKey.trim().toLowerCase();
        LayerConfigService.Layer layer = switch (key) {
            case "temp", "cloud", "wind", "rain" -> layers.layer(key)
                    .orElseThrow(() -> AppException.notFound("Không tìm thấy lớp " + key));
            default -> throw AppException.badRequest("layer chỉ nhận temp, cloud, wind hoặc rain");
        };
        String lv = level == null || level.isBlank() ? "province" : level.trim().toLowerCase();
        List<Value> values = new ArrayList<>();
        Instant newest = null;
        if (lv.equals("province")) {
            var snapshot = snapshots.regions().values();
            for (UnitCatalog.ProvinceInfo p : catalog.provinces()) {
                WeatherSnapshots.Entry e = snapshot.get(p.code());
                if (e != null && e.metrics() != null) {
                    values.add(value(p.code(), key, layer.metricField(), e.metrics(), p.lat(), p.lon()));
                    newest = max(newest, e.observedAt());
                }
            }
        } else if (lv.equals("commune")) {
            if (provinceCode == null || provinceCode.isBlank()) {
                throw AppException.badRequest("Cần tham số province khi level=commune");
            }
            if (catalog.province(provinceCode).isEmpty()) {
                throw AppException.notFound("Không tìm thấy tỉnh/thành phố " + provinceCode);
            }
            var gridSnapshot = snapshots.grid().values();
            var regionSnapshot = snapshots.regions().values();
            for (UnitCatalog.CommuneInfo c : catalog.communesOf(provinceCode)) {
                WeatherSnapshots.Entry e = grid.gridOf(c.code()).map(gridSnapshot::get).orElse(null);
                if (e == null && zones.byCommune(c.code()).isPresent()) {
                    e = regionSnapshot.get(c.code());
                }
                if (e != null && e.metrics() != null) {
                    values.add(value(c.code(), key, layer.metricField(), e.metrics(), c.lat(), c.lon()));
                    newest = max(newest, e.observedAt());
                }
            }
        } else {
            throw AppException.badRequest("level chỉ nhận province hoặc commune");
        }
        return new LayerValues(key, layer.unit(), layer.metricField(), Times.iso(newest), isStale(newest), SOURCE_LABEL, values);
    }

    public AllValues all(String level) {
        String lv = level == null || level.isBlank() ? "province" : level.trim().toLowerCase();
        if (!lv.equals("province")) {
            throw AppException.badRequest("level chỉ hỗ trợ province");
        }
        var snapshot = snapshots.regions().values();
        List<CodeMetrics> values = new ArrayList<>();
        Instant newest = null;
        for (UnitCatalog.ProvinceInfo p : catalog.provinces()) {
            WeatherSnapshots.Entry e = snapshot.get(p.code());
            if (e != null && e.metrics() != null) {
                values.add(new CodeMetrics(p.code(), e.metrics()));
                newest = max(newest, e.observedAt());
            }
        }
        return new AllValues(Times.iso(newest), isStale(newest), SOURCE_LABEL, values);
    }

    /** Thời tiết tại một xã (điểm lưới gần nhất), không có thì theo đặc khu / tỉnh. */
    public Optional<WeatherSnapshots.Entry> forUnit(String communeCode, String provinceCode) {
        if (communeCode != null) {
            if (zones.byCommune(communeCode).isPresent()) {
                WeatherSnapshots.Entry e = snapshots.regions().values().get(communeCode);
                if (e != null) {
                    return Optional.of(e);
                }
            }
            Optional<WeatherSnapshots.Entry> g = grid.gridOf(communeCode).map(id -> snapshots.grid().values().get(id));
            if (g.isPresent()) {
                return g;
            }
        }
        return provinceCode == null ? Optional.empty() : Optional.ofNullable(snapshots.regions().values().get(provinceCode));
    }

    public boolean isStale(Instant observedAt) {
        return observedAt == null || observedAt.isBefore(Instant.now().minus(props.getWeather().getStaleAfter()));
    }

    private static Value value(String code, String layerKey, String metricField, WeatherMetrics m, double lat, double lon) {
        Double v = m.value(metricField);
        Double dir = null;
        Double u = null;
        Double vv = null;
        Double probability = null;
        if (layerKey.equals("wind")) {
            dir = m.windDirection();
            if (m.windSpeed() != null && m.windDirection() != null) {
                // Quy ước khí tượng: windDirection là hướng gió thổi ĐẾN TỪ đó; u (thành phần đông), v (bắc), m/s.
                double speed = m.windSpeed() / 3.6;
                double rad = Math.toRadians(m.windDirection());
                u = GeoMath.round(-speed * Math.sin(rad), 2);
                vv = GeoMath.round(-speed * Math.cos(rad), 2);
            }
        }
        if (layerKey.equals("rain")) {
            probability = m.precipitationProbability();
        }
        return new Value(code, v, dir, u, vv, probability, lat, lon);
    }

    private static Instant max(Instant a, Instant b) {
        if (a == null) {
            return b;
        }
        return b != null && b.isAfter(a) ? b : a;
    }

    public record LayerValues(String layer, String unit, String metricField, String observedAt, boolean stale,
                              String source, List<Value> values) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Value(String code, Double value, Double windDirection, Double u, Double v, Double probability,
                        double lat, double lon) {
    }

    public record AllValues(String observedAt, boolean stale, String source, List<CodeMetrics> values) {
    }

    public record CodeMetrics(String code, WeatherMetrics metrics) {
    }
}
