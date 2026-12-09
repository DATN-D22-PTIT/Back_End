package com.weather.service1.mapper;

import com.weather.service1.constant.WeatherLayers;
import com.weather.service1.constant.WeatherSources;
import com.weather.service1.dto.response.AllValuesResponse;
import com.weather.service1.dto.response.GridValuesResponse;
import com.weather.service1.dto.response.LayerConfigResponse;
import com.weather.service1.dto.response.LayerValuesResponse;
import com.weather.service1.dto.response.ReverseGeocodeResponse;
import com.weather.service1.model.GridPoint;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.model.WeatherSnapshotEntry;
import com.weather.service1.util.GeoMathUtils;
import com.weather.service1.util.TimeUtils;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Chuyển ảnh chụp thời tiết ({@link WeatherSnapshotEntry} / {@link WeatherMetrics}) -> DTO trả về: giá trị lớp bản đồ
 * (theo tỉnh / xã và theo điểm lưới), chỉ số theo mã vùng, thời tiết tóm tắt của reverse geocode.
 * Thời gian trả về theo ISO-8601 giờ Việt Nam.
 */
@Component
public class WeatherSnapshotMapper {

    /**
     * Giá trị lớp tại một tỉnh / xã: value theo metricField của lớp; lớp gió kèm hướng gió và u / v (m/s), lớp gió giật kèm
     * hướng gió, lớp mưa kèm xác suất mưa; mọi lớp kèm chỉ số đi kèm theo WeatherLayers.EXTRAS.
     */
    public LayerValuesResponse.LayerValue toLayerValue(String code, String layerKey, String metricField, WeatherMetrics m,
                                                       double lat, double lon) {
        Double v = m.value(metricField);
        Double dir = null;
        Double u = null;
        Double vv = null;
        Double probability = null;
        if (layerKey.equals(WeatherLayers.GUSTS)) {
            dir = m.windDirection();
        }
        if (layerKey.equals(WeatherLayers.WIND)) {
            dir = m.windDirection();
            if (m.windSpeed() != null && m.windDirection() != null) {
                // Quy ước khí tượng: windDirection là hướng gió thổi ĐẾN TỪ đó; u (thành phần đông), v (bắc), m/s.
                double speed = m.windSpeed() / 3.6;
                double rad = Math.toRadians(m.windDirection());
                u = GeoMathUtils.round(-speed * Math.sin(rad), 2);
                vv = GeoMathUtils.round(-speed * Math.cos(rad), 2);
            }
        }
        if (layerKey.equals(WeatherLayers.RAIN)) {
            probability = m.precipitationProbability();
        }
        Map<String, Double> extra = new LinkedHashMap<>();
        for (String field : WeatherLayers.EXTRAS.getOrDefault(layerKey, List.of())) {
            Double x = m.value(field);
            if (x != null) {
                extra.put(field, x);
            }
        }
        return new LayerValuesResponse.LayerValue(code, v, dir, u, vv, probability, lat, lon, extra);
    }

    /**
     * Giá trị một lớp cho bản đồ; {@code observedAt} = thời điểm của số liệu mới nhất trong {@code values} (có thể null),
     * {@code time} = giờ đang hiển thị.
     */
    public LayerValuesResponse toLayerValues(String layerKey, LayerConfigResponse layer, Instant observedAt, Instant time,
                                             boolean stale, List<LayerValuesResponse.LayerValue> values) {
        return new LayerValuesResponse(layerKey, layer.unit(), layer.metricField(), TimeUtils.iso(observedAt),
                TimeUtils.iso(time), stale, WeatherSources.OPEN_METEO_LABEL, values);
    }

    /** Giá trị lớp tại một điểm lưới: value theo metricField của lớp (có thể null), lớp gió / gió giật kèm hướng gió. */
    public GridValuesResponse.GridValue toGridValue(GridPoint point, String layerKey, String metricField, WeatherMetrics m) {
        Double dir = layerKey.equals(WeatherLayers.WIND) || layerKey.equals(WeatherLayers.GUSTS) ? m.windDirection() : null;
        return new GridValuesResponse.GridValue(point.lat(), point.lon(), m.value(metricField), dir);
    }

    /**
     * Giá trị một lớp tại các điểm lưới; {@code observedAt} = thời điểm của số liệu mới nhất trong {@code points} (có thể null),
     * {@code time} = giờ đang hiển thị.
     */
    public GridValuesResponse toGridValues(String layerKey, LayerConfigResponse layer, Instant observedAt, Instant time,
                                           boolean stale, List<GridValuesResponse.GridValue> points) {
        return new GridValuesResponse(layerKey, layer.unit(), layer.metricField(), TimeUtils.iso(observedAt),
                TimeUtils.iso(time), stale, WeatherSources.OPEN_METEO_LABEL, points);
    }

    public AllValuesResponse.CodeMetrics toCodeMetrics(String code, WeatherMetrics metrics) {
        return new AllValuesResponse.CodeMetrics(code, metrics);
    }

    /** Toàn bộ chỉ số của các tỉnh; {@code observedAt} = thời điểm quan trắc mới nhất (có thể null). */
    public AllValuesResponse toAllValues(Instant observedAt, boolean stale, List<AllValuesResponse.CodeMetrics> values) {
        return new AllValuesResponse(TimeUtils.iso(observedAt), stale, WeatherSources.OPEN_METEO_LABEL, values);
    }

    /** Thời tiết tóm tắt kèm kết quả reverse geocode ({@code e.metrics()} khác null). */
    public ReverseGeocodeResponse.WeatherBrief toWeatherBrief(WeatherSnapshotEntry e) {
        WeatherMetrics m = e.metrics();
        return new ReverseGeocodeResponse.WeatherBrief(m.temp(), m.humidity(), m.cloudCover(), m.windSpeed(), m.windDirection(),
                m.precipitation(), m.weatherCode(), TimeUtils.iso(e.observedAt()));
    }
}
