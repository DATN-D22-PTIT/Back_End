package com.weather.service1.mapper;

import com.weather.service1.client.OpenMeteoClient;
import com.weather.service1.model.WeatherGridData;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.model.WeatherSnapshotEntry;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Chuyển đổi thời tiết lưới: kết quả Open-Meteo -> {@link WeatherGridData} (time-series), bản ghi mới nhất của một điểm
 * lưới -> mục ảnh chụp. Mapper không phụ thuộc repository: service tách observedAt / metrics từ dòng $group rồi truyền vào.
 */
@Component
public class WeatherGridDataMapper {

    /** Thời tiết hiện tại của một điểm lưới (location.id = gridId) -> bản ghi weather_grid_data. */
    public WeatherGridData toModel(OpenMeteoClient.CurrentWeather r, String sourceCode) {
        return WeatherGridData.builder()
                .observedAt(r.observedAt())
                .meta(new WeatherGridData.Meta(r.location().id(), sourceCode))
                .metrics(r.metrics())
                .build();
    }

    /** Bản ghi mới nhất của một điểm lưới (observedAt + metrics) -> mục ảnh chụp lưới. */
    public WeatherSnapshotEntry toSnapshotEntry(Instant observedAt, WeatherMetrics metrics) {
        return new WeatherSnapshotEntry(observedAt, metrics);
    }
}
