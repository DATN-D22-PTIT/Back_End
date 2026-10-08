package com.weather.service2.service;

import java.time.Instant;

/** Nạp dự báo Open-Meteo vào DB khi dữ liệu đã cũ (UC2.3 / UC2.4). */
public interface ForecastIngestionService {

    /**
     * Bảo đảm vùng có dự báo còn mới: trong app.forecast.refresh-window (tỉnh, mã 2 chữ số) hoặc commune-refresh-window
     * (xã / phường) và đúng phiên bản bộ chỉ số hiện hành (constant/MetricsSchema); không thì gọi Open-Meteo, tính chỉ số
     * thêm và ghi DB. Trả issuedAt của bản dự báo mới nhất hiện có. Ném ForecastUpstreamException nếu gọi nguồn thất bại.
     */
    Instant ensureFresh(String regionCode, double lat, double lon);
}
