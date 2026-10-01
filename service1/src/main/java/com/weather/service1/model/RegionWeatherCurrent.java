package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.FieldType;
import org.springframework.data.mongodb.core.mapping.MongoId;

import java.time.Instant;

/**
 * Thời tiết hiện tại mới nhất của một vùng (collection region_weather_current): 34 tỉnh + 2 đặc khu (20333 / 22736).
 * Job tỉnh ghi đè cả bản ghi mỗi lượt.
 */
@Document(collection = MongoCollections.REGION_WEATHER_CURRENT)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RegionWeatherCurrent {

    /** Mã vùng (mã tỉnh hoặc mã đặc khu). */
    @MongoId(FieldType.STRING)
    private String id;

    private Instant observedAt;

    private WeatherMetrics metrics;

    private String sourceCode;

    /** Điểm đã lấy thời tiết (tâm tỉnh / đảo chính của đặc khu). */
    private GeoJsonPoint location;

    private Instant updatedAt;
}
