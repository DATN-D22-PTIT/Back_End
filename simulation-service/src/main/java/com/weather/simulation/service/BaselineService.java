package com.weather.simulation.service;

import com.weather.simulation.dto.response.BaselineRegionResponse;
import com.weather.simulation.model.BaselinePoint;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Baseline theo giờ của các tỉnh (đọc thẳng weather_db, chỉ đọc). Ưu tiên từng giờ: lượt phát hành mới nhất trong
 * hourly_forecasts (EXTERNAL_API / OPEN_METEO) -> forecast_archive (bản mới nhất phủ giờ đó) -> observed_weather_history
 * (HOURLY). Giờ không có số liệu: source null, mọi chỉ số null.
 */
public interface BaselineService {

    /**
     * GET /simulation/baseline: kiểm tra tham số (tỉnh tồn tại, số tỉnh, khoảng thời gian theo app.simulation.limits; start
     * null = đầu giờ hiện tại, hours null = app.simulation.default-hours) rồi trả baseline theo thứ tự tỉnh đã truyền.
     */
    List<BaselineRegionResponse> getBaseline(List<String> regionCodes, Instant start, Integer hours);

    /**
     * Baseline đủ {@code hours} giờ từ {@code start} (đã làm tròn giờ) cho từng tỉnh, không kiểm tra giới hạn (dùng khi chạy
     * mô phỏng). Khóa = mã tỉnh, giá trị = danh sách theo giờ tăng dần.
     */
    Map<String, List<BaselinePoint>> loadBaseline(Collection<String> regionCodes, Instant start, int hours);

    /** Như {@link #loadBaseline} nhưng chỉ lấy quan trắc (mô phỏng đợt thời tiết có thật: nền là diễn biến thực tế). */
    Map<String, List<BaselinePoint>> loadObserved(Collection<String> regionCodes, Instant start, int hours);
}
