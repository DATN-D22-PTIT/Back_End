package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Thời tiết một điểm lưới tại một thời điểm (collection time-series weather_grid_data: timeField observedAt,
 * metaField meta, granularity minutes, TTL 30 ngày; do config/MongoIndexInitializer tạo). Chỉ thêm mới, không sửa.
 * <p>Index: ix_grid_data_point_time (meta.gridId, observedAt -1).
 */
@Document(collection = MongoCollections.WEATHER_GRID_DATA)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeatherGridData {

    /** ObjectId do driver sinh khi ghi (không dùng khi đọc). */
    @Id
    private String id;

    private Instant observedAt;

    private Meta meta;

    private WeatherMetrics metrics;

    /** metaField của time-series. */
    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Meta {

        /** _id của grid_points ("lat,lon"). */
        private String gridId;

        private String sourceCode;
    }
}
