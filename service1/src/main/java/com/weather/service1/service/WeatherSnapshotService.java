package com.weather.service1.service;

import com.weather.service1.model.WeatherSnapshot;

/**
 * Ảnh chụp thời tiết mới nhất: theo vùng (region_weather_current) và theo điểm lưới (weather_grid_data).
 * Đọc qua Hazelcast "weather-current" (TTL 900s) -> MongoDB. Job ghi xong sẽ cập nhật lại cache.
 * Ngoài ảnh chụp chung "snapshot:regions", mỗi vùng còn được ghi theo khóa mã vùng ("01", "20333"...) như quy ước
 * của hazelcast-service để service khác đọc được.
 */
public interface WeatherSnapshotService {

    /** Thời tiết hiện tại theo mã vùng (34 tỉnh + 2 đặc khu). */
    WeatherSnapshot regions();

    /** Giá trị mới nhất của mỗi điểm lưới (gridId -> thời tiết). */
    WeatherSnapshot grid();

    /** Gọi sau khi job ghi dữ liệu mới. */
    void refreshRegions();

    /** Nạp lại ảnh chụp lưới từ MongoDB vào cache (gọi sau job lưới). */
    void refreshGrid();

    /** Đọc thẳng từ MongoDB (không qua cache) giá trị mới nhất của mỗi điểm lưới trong app.weather.grid-lookback (mặc định 6 giờ). */
    WeatherSnapshot loadGrid();
}
