package com.weather.service2.service;

import com.weather.service2.model.HourlyForecast;

import java.time.Instant;
import java.util.List;

/** Lưu trữ chuỗi dự báo giờ của tỉnh vào forecast_archive (dữ liệu huấn luyện / đánh giá AI). */
public interface ForecastArchiveService {

    /**
     * Ghi (upsert theo (regionCode, issuedAt)) chuỗi dự báo của một lượt phát hành vừa nạp. Chỉ áp dụng cho tỉnh (mã 2 chữ số)
     * và khi app.forecast.archive.enabled = true; chuỗi dài tối đa app.forecast.archive.max-lead-hours giờ. Không bao giờ ném
     * lỗi (lỗi ghi chỉ log WARN để lượt nạp dự báo vẫn thành công). Trả true nếu đã ghi.
     */
    boolean archive(String regionCode, Instant issuedAt, List<HourlyForecast> hours);
}
