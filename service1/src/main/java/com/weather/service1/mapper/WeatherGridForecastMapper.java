package com.weather.service1.mapper;

import com.weather.service1.dto.response.WeatherTimesResponse;
import com.weather.service1.model.WeatherGridForecast;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.model.WeatherSnapshotEntry;
import com.weather.service1.util.TimeUtils;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;

/**
 * Chuyển đổi dự báo lưới: một giờ dự báo của Open-Meteo -> {@link WeatherGridForecast}, bản ghi -> mục ảnh chụp, các mốc giờ
 * -> {@link WeatherTimesResponse}.
 */
@Component
public class WeatherGridForecastMapper {

    /** Một giờ dự báo của một điểm (pointId = gridId hoặc mã tỉnh, kind GRID | PROVINCE). */
    public WeatherGridForecast toModel(String pointId, String kind, Instant time, Instant issuedAt, WeatherMetrics metrics) {
        return WeatherGridForecast.builder()
                .pointId(pointId)
                .kind(kind)
                .time(time)
                .issuedAt(issuedAt)
                .metrics(metrics)
                .build();
    }

    /** Bản ghi dự báo -> mục ảnh chụp (observedAt = giờ dự báo). */
    public WeatherSnapshotEntry toSnapshotEntry(WeatherGridForecast f) {
        return new WeatherSnapshotEntry(f.getTime(), f.getMetrics());
    }

    /** Thanh thời gian: lượt phát hành (có thể null), giờ hiện tại, các mốc giờ (ISO +07:00). */
    public WeatherTimesResponse toTimes(Instant issuedAt, Instant current, List<Instant> times) {
        return new WeatherTimesResponse(TimeUtils.iso(issuedAt), TimeUtils.iso(current), times.stream().map(TimeUtils::iso).toList());
    }
}
