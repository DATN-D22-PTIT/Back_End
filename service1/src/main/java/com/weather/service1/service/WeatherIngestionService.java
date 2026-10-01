package com.weather.service1.service;

import java.time.Instant;
import java.util.Optional;

/**
 * Job nạp thời tiết từ Open-Meteo:
 * <ul>
 *   <li>tỉnh: 34 tâm tỉnh + 2 điểm đảo (cell_selection=sea) -> region_weather_current (_id = mã tỉnh; đảo lưu theo mã đặc khu 20333/22736);</li>
 *   <li>lưới: các điểm của {@link GridService} -> weather_grid_data (time-series).</li>
 * </ul>
 * Mỗi lần chạy ghi 1 bản raw_weather_ingestions và cập nhật weather_data_sources.OPEN_METEO (lastSyncAt/status).
 */
public interface WeatherIngestionService {

    /** Thời tiết hiện tại cho 34 tỉnh + 2 đặc khu. Trả số bản ghi đã ghi (-1 nếu đang chạy). */
    int runProvinceJob();

    /** Thời tiết hiện tại cho lưới điểm -> weather_grid_data. Bỏ qua điểm đã có bản ghi cùng observedAt. */
    int runGridJob();

    /** updatedAt của bản ghi region_weather_current mới nhất (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestProvinceUpdate();

    /** observedAt của bản ghi weather_grid_data mới nhất (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestGridObservation();
}
