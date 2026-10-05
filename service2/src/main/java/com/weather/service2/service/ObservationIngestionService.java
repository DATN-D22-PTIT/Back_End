package com.weather.service2.service;

/** Nạp quan trắc thực tế vào observed_weather_history (tiền đề UC2.5). */
public interface ObservationIngestionService {

    /** Nạp lại quan trắc các ngày gần đây cho toàn bộ tỉnh; trả số bản ghi đã thêm. */
    int ingestRecent();
}
