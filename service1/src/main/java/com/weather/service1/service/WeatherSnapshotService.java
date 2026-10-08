package com.weather.service1.service;

import com.weather.service1.model.WeatherSnapshot;

import java.time.Instant;
import java.util.Collection;

/**
 * Ảnh chụp thời tiết: hiện tại theo vùng (region_weather_current), hiện tại theo điểm lưới (giờ hiện tại của
 * weather_grid_forecast, thiếu thì bản mới nhất của weather_grid_data) và dự báo của mọi điểm (lưới + tỉnh) tại một giờ.
 * Đọc qua Hazelcast "weather-current" -> MongoDB; job ghi xong sẽ cập nhật lại cache. Ngoài ảnh chụp chung "snapshot:regions",
 * mỗi vùng còn được ghi theo khóa mã vùng ("01", "20333"...) như quy ước của hazelcast-service để service khác đọc được.
 */
public interface WeatherSnapshotService {

    /** Thời tiết hiện tại theo mã vùng (34 tỉnh + 2 đặc khu). */
    WeatherSnapshot regions();

    /**
     * Giá trị giờ hiện tại của mỗi điểm lưới (gridId -> thời tiết): dự báo lưới tại đầu giờ hiện tại (observedAt = đầu giờ),
     * điểm thiếu thì bản mới nhất của weather_grid_data trong app.weather.grid-lookback. Cache tới hết giờ hiện tại (tối đa
     * app.weather.grid-cache-ttl).
     */
    WeatherSnapshot grid();

    /**
     * Dự báo của mọi điểm (gridId / mã tỉnh -> thời tiết, observedAt = {@code hour}) tại giờ {@code hour} (đầu giờ), issuedAt =
     * lượt phát hành; chưa có dự báo -> ảnh chụp rỗng. Cache app.weather.grid-cache-ttl (không cache ảnh chụp rỗng).
     */
    WeatherSnapshot forecast(Instant hour);

    /** Gọi sau khi job tỉnh ghi dữ liệu mới. */
    void refreshRegions();

    /** Nạp lại ảnh chụp lưới giờ hiện tại từ MongoDB vào cache (gọi sau job dự báo lưới). */
    void refreshGrid();

    /** Nạp lại ảnh chụp dự báo của các giờ {@code hours} (gọi sau job dự báo lưới). */
    void refreshForecast(Collection<Instant> hours);

    /** Đọc thẳng từ MongoDB (không qua cache) ảnh chụp lưới giờ hiện tại như {@link #grid()}. */
    WeatherSnapshot loadGrid();
}
