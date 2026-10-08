package com.weather.service1.service;

import com.weather.service1.dto.response.MarineListResponse;
import com.weather.service1.dto.response.MarinePointResponse;
import com.weather.service1.model.MarineForecast;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Dự báo biển (Open-Meteo Marine) tại các điểm của app.marine.points: điểm ngoài khơi của 21 tỉnh ven biển (COAST) và điểm biển
 * / đảo (SEA, gồm Hoàng Sa, Trường Sa). Job 3 giờ ghi marine_forecasts; API chỉ đọc MongoDB.
 */
public interface MarineService {

    /**
     * Lượt job: gọi Open-Meteo Marine cho mọi điểm, ghi đè marine_forecasts, xóa điểm không còn trong cấu hình, ghi
     * raw_weather_ingestions / weather_data_sources.OPEN_METEO_MARINE. Không ném lỗi. Trả số điểm đã ghi (-1 nếu đang chạy).
     */
    int runRefreshJob();

    /** issuedAt của lượt mới nhất (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestIssue();

    /** Giờ hiện tại của mọi điểm theo thứ tự cấu hình (điểm chưa có số liệu: chỉ số null). */
    MarineListResponse points();

    /**
     * Chuỗi theo giờ ({@code hours} mốc từ giờ hiện tại; mặc định app.marine.default-hours, lớn hơn max-hours -> max-hours, nhỏ
     * hơn 1 -> 1) và theo ngày của một điểm. Điểm lạ -> 404 marine.point.notFound; điểm chưa có số liệu -> hourly / daily rỗng.
     */
    MarinePointResponse point(String id, Integer hours);

    /**
     * Như {@link #point} cho điểm ngoài khơi (COAST) của tỉnh; tỉnh không giáp biển -> empty (data null). Tỉnh lạ -> 404
     * boundary.province.notFound.
     */
    Optional<MarinePointResponse> nearest(String provinceCode, Integer hours);

    /** Các giờ trong [from, to) của điểm ngoài khơi theo mã tỉnh ven biển (cho cảnh báo biển động). */
    Map<String, List<MarineForecast.Hour>> coastalHours(Instant from, Instant to);
}
