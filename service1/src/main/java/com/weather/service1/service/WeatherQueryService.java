package com.weather.service1.service;

import com.weather.service1.dto.response.AllValuesResponse;
import com.weather.service1.dto.response.GridValuesResponse;
import com.weather.service1.dto.response.LayerValuesResponse;
import com.weather.service1.dto.response.WeatherTimesResponse;
import com.weather.service1.model.WeatherSnapshotEntry;

import java.time.Instant;
import java.util.Optional;

/**
 * Đọc thời tiết cho bản đồ (không bao giờ gọi Open-Meteo trong luồng request): cấp tỉnh từ region_weather_current (4 lớp
 * temp / cloud / wind / rain ở thời điểm hiện tại) hoặc dự báo của điểm tỉnh (lớp khác, hoặc khi có time), cấp xã và bản đồ
 * nhiệt từ điểm lưới gần tâm xã nhất / mọi điểm lưới (giờ hiện tại hoặc giờ dự báo time).
 * <p>Tham số {@code time} (tùy chọn): ISO-8601 (vd. "2026-10-07T15:00:00+07:00" hoặc giờ địa phương "2026-10-07T15:00"), làm
 * tròn xuống đầu giờ, trong [giờ hiện tại − app.weather.time-past-grace, giờ hiện tại + app.weather.timeline-hours − 1];
 * sai định dạng -> 400 weather.time.invalid, ngoài khoảng -> 400 weather.time.outOfRange.
 */
public interface WeatherQueryService {

    /**
     * Giá trị lớp theo cấp province|commune (commune cần provinceCode) tại giờ {@code time} (null = hiện tại). Khóa lớp hợp lệ là
     * các lớp của {@link LayerConfigService#layer(String)} (12 lớp mặc định và lớp thêm trong DB, chỉ khi đang bật; không phân
     * biệt hoa thường); khóa lạ hoặc lớp đang tắt -> 400 weather.layer.invalid. Cấp xã đọc dữ liệu lưới nên stale theo
     * app.weather.grid-stale-after; giá trị theo dự báo stale khi lượt phát hành cũ hơn app.weather.forecast-stale-after.
     */
    LayerValuesResponse layer(String layerKey, String level, String provinceCode, String time);

    /**
     * Giá trị một lớp tại mọi điểm lưới (đất liền + 2 điểm biển Hoàng Sa / Trường Sa) để vẽ bản đồ nhiệt (UC1.5): giờ hiện tại
     * ({@link WeatherSnapshotService#grid()}) hoặc giờ dự báo {@code time}. Điểm chưa có giá trị bị bỏ qua. Khóa lớp kiểm tra như
     * {@link #layer}.
     */
    GridValuesResponse grid(String layerKey, String time);

    /** Các mốc giờ có dự báo lưới (thanh thời gian 48 giờ). */
    WeatherTimesResponse times();

    /** Toàn bộ chỉ số hiện tại của 34 tỉnh (chỉ hỗ trợ level = province). */
    AllValuesResponse all(String level);

    /** Thời tiết tại một xã (điểm lưới gần nhất), không có thì theo đặc khu / tỉnh. */
    Optional<WeatherSnapshotEntry> forUnit(String communeCode, String provinceCode);

    /** Dữ liệu cũ hơn app.weather.stale-after (hoặc chưa có) thì coi là stale. */
    boolean isStale(Instant observedAt);
}
