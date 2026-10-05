package com.weather.service1.service;

import java.time.Instant;
import java.util.Optional;

/**
 * Job nạp thời tiết từ Open-Meteo:
 * <ul>
 *   <li>tỉnh: 34 tâm tỉnh + 2 điểm đảo (cell_selection=sea) -> region_weather_current (_id = mã tỉnh; đảo lưu theo mã đặc khu 20333/22736);</li>
 *   <li>lưới: các điểm của {@link GridService} -> weather_grid_data (time-series);</li>
 *   <li>dự báo theo giờ: 34 tâm tỉnh -> hourly_forecasts (nguồn cho {@link AdvisoryService}).</li>
 * </ul>
 * Mỗi lần chạy ghi 1 bản raw_weather_ingestions và cập nhật weather_data_sources.OPEN_METEO (lastSyncAt/status).
 */
public interface WeatherIngestionService {

    /** Thời tiết hiện tại cho 34 tỉnh + 2 đặc khu. Trả số bản ghi đã ghi (-1 nếu đang chạy). */
    int runProvinceJob();

    /** Thời tiết hiện tại cho lưới điểm -> weather_grid_data. Bỏ qua điểm đã có bản ghi cùng observedAt. */
    int runGridJob();

    /**
     * Dự báo theo giờ cho 34 tâm tỉnh trong một request gộp: các giờ đã qua của hôm nay (từ 00:00 giờ địa phương, để luật
     * theo ngày có đủ dữ liệu) cộng app.advisory.horizon-hours giờ tới. Upsert hourly_forecasts với lượt phát hành
     * {@code issuedAt} (= mốc bắt đầu lượt job; sourceType EXTERNAL_API, sourceCode OPEN_METEO), mỗi tỉnh chỉ giữ
     * app.advisory.keep-issuances lượt mới nhất, rồi làm mới cache cảnh báo. Trả số bản ghi đã thêm / cập nhật
     * (-1 nếu đang chạy).
     */
    int runForecastJob(Instant issuedAt);

    /** issuedAt mới nhất của hourly_forecasts nguồn Open-Meteo (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestForecastIssuance();

    /** updatedAt của bản ghi region_weather_current mới nhất (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestProvinceUpdate();

    /** observedAt của bản ghi weather_grid_data mới nhất (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestGridObservation();
}
