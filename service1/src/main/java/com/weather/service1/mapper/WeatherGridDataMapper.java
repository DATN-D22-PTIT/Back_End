package com.weather.service1.mapper;

import com.weather.service1.model.WeatherGridData;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.model.WeatherSnapshotEntry;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Chuyển đổi thời tiết lưới: giá trị giờ hiện tại của dự báo lưới -> {@link WeatherGridData} (time-series), bản ghi mới nhất của một điểm
 * lưới -> mục ảnh chụp. Mapper không phụ thuộc repository: service tách observedAt / metrics từ dòng $group rồi truyền vào.
 */
@Component
public class WeatherGridDataMapper {

    /** Giá trị giờ hiện tại của một điểm lưới (từ dự báo lưới) -> bản ghi weather_grid_data (observedAt = đầu giờ). */
    public WeatherGridData toModel(String gridId, Instant observedAt, WeatherMetrics metrics, String sourceCode) {
        return WeatherGridData.builder()
                .observedAt(observedAt)
                .meta(new WeatherGridData.Meta(gridId, sourceCode))
                .metrics(metrics)
                .build();
    }

    /** Bản ghi mới nhất của một điểm lưới (observedAt + metrics) -> mục ảnh chụp lưới. */
    public WeatherSnapshotEntry toSnapshotEntry(Instant observedAt, WeatherMetrics metrics) {
        return new WeatherSnapshotEntry(observedAt, metrics);
    }
}
