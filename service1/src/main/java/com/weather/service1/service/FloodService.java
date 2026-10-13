package com.weather.service1.service;

import com.weather.service1.dto.response.FloodListResponse;
import com.weather.service1.dto.response.FloodStationResponse;
import com.weather.service1.model.FloodOutlook;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Lũ sông (Open-Meteo Flood API, GloFAS) tại các trạm của app.flood.stations: job hằng ngày lấy lưu lượng past-days ngày qua
 * + forecast-days ngày tới (river_discharge), job ngưỡng tính P50 / P90 / P98 từ threshold-years năm lưu lượng ngày cho vài trạm
 * mỗi lượt (river_stations). Mức NORMAL / HIGH / VERY_HIGH là mức tương đối theo khí hậu của trạm, không phải báo động chính
 * thức BĐ1-BĐ3. API chỉ đọc MongoDB.
 */
public interface FloodService {

    /**
     * Lượt job hằng ngày: ghi thông tin trạm (river_stations, không đụng ngưỡng), lưu lượng (river_discharge), xóa trạm không
     * còn trong cấu hình, ghi raw_weather_ingestions / weather_data_sources.OPEN_METEO_FLOOD. Không ném lỗi. Trả số trạm đã ghi
     * (-1 nếu đang chạy).
     */
    int runRefreshJob();

    /**
     * Lượt job ngưỡng: tối đa app.flood.threshold-batch trạm chưa có ngưỡng (hoặc ngưỡng cũ hơn threshold-refresh), mỗi trạm
     * một request lịch sử threshold-years năm (~78 lượt gọi), nghỉ request-delay giữa hai trạm. Không ném lỗi. Trả số trạm đã
     * tính (-1 nếu đang chạy).
     */
    int runThresholdJob();

    /** issuedAt của lượt lưu lượng mới nhất (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestIssue();

    /** Mọi trạm theo thứ tự cấu hình: hôm nay, mức, đỉnh trong app.flood.outlook-days ngày, ngưỡng. */
    FloodListResponse stations();

    /**
     * Lưu lượng theo ngày của một trạm: past-days ngày qua + {@code days} ngày từ hôm nay (mặc định app.flood.default-days, lớn
     * hơn max-days -> max-days, nhỏ hơn 1 -> 1). Trạm lạ -> 404 flood.station.notFound.
     */
    FloodStationResponse station(String id, Integer days);

    /** Lưu lượng theo ngày kèm ngưỡng của mọi trạm (cho cảnh báo FLOOD). */
    List<FloodOutlook> outlook();
}
