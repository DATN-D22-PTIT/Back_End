package com.weather.service1.service;

import com.weather.service1.dto.response.StormListResponse;
import com.weather.service1.dto.response.StormResponse;
import com.weather.service1.model.TropicalCyclone;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Bão / áp thấp nhiệt đới từ GDACS (EC-JRC / Liên Hợp Quốc): job 30 phút lấy danh sách sự kiện TC + đường đi / nón dự báo của
 * lượt mới nhất, giữ bão có đường đi cắt hộp app.storm.box (95-140°E, 0-30°N) còn hoạt động hoặc tan chưa quá
 * app.storm.recent-days, tính cấp (thang Việt Nam), khoảng cách tới đất liền / Hoàng Sa / Trường Sa, affectsVietnam; ghi
 * tropical_cyclones. API chỉ đọc MongoDB.
 */
public interface StormService {

    /**
     * Lượt job (không tốn hạn mức Open-Meteo): GDACS -> tropical_cyclones; lượt GDACS không đổi thì dùng lại đường đi đã lưu;
     * bão không còn "iscurrent" thì active = false. Ghi raw_weather_ingestions / weather_data_sources.GDACS. Không ném lỗi.
     * Trả số bão đã ghi (-1 nếu đang chạy).
     */
    int runRefreshJob();

    /** fetchedAt của lượt job mới nhất (chưa có -> empty; lỗi đọc DB được ném ra). */
    Optional<Instant> latestFetch();

    /**
     * Bão còn hoạt động hoặc có vị trí mới nhất trong {@code days} ngày qua (mặc định app.storm.recent-days, lớn hơn max-days ->
     * max-days, nhỏ hơn 1 -> 1), mới nhất trước.
     */
    StormListResponse list(Integer days);

    /** Một cơn bão; id lạ -> 404 storm.notFound. */
    StormResponse storm(String id);

    /** Bão GDACS còn theo dõi (cho cảnh báo STORM). */
    List<TropicalCyclone> activeStorms();
}
