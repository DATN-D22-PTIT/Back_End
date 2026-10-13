package com.weather.service1.service;

import java.time.Instant;
import java.util.Optional;

/**
 * Job nạp thời tiết từ Open-Meteo /v1/forecast:
 * <ul>
 *   <li>tỉnh (15 phút): 34 tâm tỉnh + 2 điểm đảo (cell_selection=sea) -> region_weather_current (_id = mã tỉnh; đảo lưu theo
 *       mã đặc khu 20333/22736), 10 biến hiện tại;</li>
 *   <li>dự báo lưới (3 giờ): các điểm của {@link GridService} + 34 điểm tỉnh (cùng tọa độ job tỉnh), 16 biến theo giờ, giờ trước
 *       + 48 giờ tới -> weather_grid_forecast; giá trị giờ hiện tại của điểm lưới ghi thêm vào weather_grid_data.</li>
 * </ul>
 * Mỗi lần chạy ghi 1 bản raw_weather_ingestions và cập nhật weather_data_sources.OPEN_METEO (lastSyncAt/status).
 */
public interface WeatherIngestionService {

    /** Thời tiết hiện tại cho 34 tỉnh + 2 đặc khu. Trả số bản ghi đã ghi (-1 nếu đang chạy). */
    int runProvinceJob();

    /**
     * Dự báo theo giờ của lưới + điểm tỉnh -> weather_grid_forecast (upsert theo điểm + giờ), giá trị giờ hiện tại của điểm lưới
     * -> weather_grid_data (bỏ qua điểm đã có bản ghi cùng observedAt), rồi làm mới ảnh chụp lưới / dự báo. Trả số bản ghi dự báo
     * đã ghi (-1 nếu đang chạy, 0 nếu lỗi).
     */
    int runGridForecastJob();

    /** updatedAt của bản ghi region_weather_current mới nhất (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestProvinceUpdate();

    /** issuedAt của lượt dự báo lưới mới nhất (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestGridForecastIssue();
}
