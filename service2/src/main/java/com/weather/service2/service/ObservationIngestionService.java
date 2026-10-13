package com.weather.service2.service;

/** Nạp quan trắc thực tế vào observed_weather_history (tiền đề UC2.5). */
public interface ObservationIngestionService {

    /**
     * Nạp lại quan trắc app.forecast.observation-backfill-days ngày gần nhất (tới hết hôm nay) cho toàn bộ tỉnh, ghi đè các giờ
     * đã lưu (không tạo bản trùng); trả số giờ đã ghi (thêm mới hoặc ghi đè).
     */
    int ingestRecent();
}
