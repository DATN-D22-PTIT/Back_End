package com.weather.service1.mapper;

import com.weather.service1.client.OpenMeteoClient;
import com.weather.service1.model.RegionWeatherCurrent;
import com.weather.service1.model.WeatherSnapshotEntry;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Component;

import java.time.Instant;

/** Chuyển đổi thời tiết theo vùng: kết quả Open-Meteo -> {@link RegionWeatherCurrent}, bản ghi -> mục ảnh chụp. */
@Component
public class RegionWeatherMapper {

    /** Thời tiết hiện tại của một vùng (_id = mã tỉnh / mã đặc khu) -> bản ghi region_weather_current (ghi đè cả bản ghi). */
    public RegionWeatherCurrent toModel(OpenMeteoClient.CurrentWeather r, String sourceCode, Instant updatedAt) {
        return RegionWeatherCurrent.builder()
                .id(r.location().id())
                .observedAt(r.observedAt())
                .metrics(r.metrics())
                .sourceCode(sourceCode)
                .location(new GeoJsonPoint(r.location().lon(), r.location().lat()))
                .updatedAt(updatedAt)
                .build();
    }

    public WeatherSnapshotEntry toSnapshotEntry(RegionWeatherCurrent r) {
        return new WeatherSnapshotEntry(r.getObservedAt(), r.getMetrics());
    }
}
