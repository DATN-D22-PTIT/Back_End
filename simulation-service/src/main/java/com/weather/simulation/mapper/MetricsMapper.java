package com.weather.simulation.mapper;

import com.weather.simulation.client.dto.EngineHourValues;
import com.weather.simulation.dto.response.BaselineRegionResponse;
import com.weather.simulation.dto.response.MetricsResponse;
import com.weather.simulation.model.BaselinePoint;
import com.weather.simulation.model.MetricValues;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/** Chuyển đổi bộ sáu chỉ số giữa model, DTO API và DTO ai-engine. */
@Component
public class MetricsMapper {

    public MetricsResponse toResponse(MetricValues m) {
        MetricValues v = m == null ? MetricValues.EMPTY : m;
        return new MetricsResponse(v.temp(), v.humidity(), v.precipitation(), v.windSpeed(), v.windDirection(),
                v.pressure(), v.cloudCover());
    }

    public BaselineRegionResponse toBaselineRegion(String regionCode, String regionName, List<BaselinePoint> points) {
        List<BaselineRegionResponse.Hour> hours = points.stream().map(this::toBaselineHour).toList();
        return new BaselineRegionResponse(regionCode, regionName, hours);
    }

    public BaselineRegionResponse.Hour toBaselineHour(BaselinePoint p) {
        MetricValues v = p.metrics() == null ? MetricValues.EMPTY : p.metrics();
        return new BaselineRegionResponse.Hour(p.time(), p.source(), v.temp(), v.humidity(), v.precipitation(),
                v.windSpeed(), v.windDirection(), v.pressure(), v.cloudCover());
    }

    /** Baseline một giờ -> phần tử baseline trong request ai-engine. */
    public EngineHourValues toEngine(BaselinePoint p) {
        MetricValues v = p.metrics() == null ? MetricValues.EMPTY : p.metrics();
        return new EngineHourValues(p.time(), v.temp(), v.humidity(), v.precipitation(), v.windSpeed(), v.windDirection(),
                v.pressure(), v.cloudCover());
    }

    /** Một giờ trong phản hồi ai-engine -> bộ chỉ số dự đoán. */
    public MetricValues fromEngine(EngineHourValues h) {
        if (h == null) {
            return MetricValues.EMPTY;
        }
        return new MetricValues(h.temp(), h.humidity(), h.precipitation(), h.windSpeed(), h.windDirection(),
                h.pressure(), h.cloudCover());
    }

    /** Baseline rỗng (không có số liệu) tại {@code time}. */
    public BaselinePoint emptyPoint(Instant time) {
        return new BaselinePoint(time, null, MetricValues.EMPTY);
    }
}
