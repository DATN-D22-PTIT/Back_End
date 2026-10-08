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
 * Dự báo một giờ của một điểm (collection weather_grid_forecast): điểm lưới (pointId = "lat,lon" của grid_points) hoặc
 * điểm tỉnh (pointId = mã tỉnh, cùng tọa độ với job tỉnh 15 phút). Job dự báo lưới 3 giờ ghi đè (upsert theo pointId + time)
 * các giờ tới của mọi điểm; bản ghi tự xóa khi time đã qua 1 ngày (TTL).
 * <p>Index (config/MongoIndexInitializer): ux_grid_forecast_point_time (pointId, time) unique, ttl_grid_forecast_time (time),
 * ix_grid_forecast_issued (issuedAt -1).
 */
@Document(collection = MongoCollections.WEATHER_GRID_FORECAST)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WeatherGridForecast {

    public static final String KIND_GRID = "GRID";
    public static final String KIND_PROVINCE = "PROVINCE";

    /** ObjectId do driver sinh khi thêm mới (thay thế bản ghi cũ giữ nguyên _id). */
    @Id
    private String id;

    /** _id của grid_points ("lat,lon") hoặc mã tỉnh ("01"). */
    private String pointId;

    /** {@link #KIND_GRID} | {@link #KIND_PROVINCE}. */
    private String kind;

    /** Mốc giờ dự báo (đầu giờ). */
    private Instant time;

    /** Lượt phát hành (lúc job lấy dự báo). */
    private Instant issuedAt;

    private WeatherMetrics metrics;
}
