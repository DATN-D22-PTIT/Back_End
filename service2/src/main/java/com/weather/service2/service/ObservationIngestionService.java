package com.weather.service2.service;

/** Nạp quan trắc thực tế vào observed_weather_history (tiền đề UC2.5, dữ liệu đánh giá / huấn luyện AI). */
public interface ObservationIngestionService {

    /**
     * Nạp lại quan trắc app.forecast.observation-backfill-days ngày gần nhất (tới hết hôm nay) cho toàn bộ tỉnh, ghi đè các giờ
     * đã lưu (không tạo bản trùng, meta.sourceCode = OPEN_METEO_ARCHIVE); ghi một bản raw_weather_ingestions cho lượt chạy và
     * cập nhật trạng thái nguồn OPEN_METEO_ARCHIVE (ACTIVE / ERROR, không đổi INACTIVE). Hai lượt không chạy chồng nhau trong
     * một instance. Trả số giờ đã ghi (thêm mới hoặc ghi đè).
     */
    int ingestRecent();

    /**
     * true nếu nguồn OPEN_METEO_ARCHIVE đang bị quản trị viên tắt (weather_data_sources.status = INACTIVE): job theo lịch bỏ
     * qua lượt chạy. Chưa có bản ghi nguồn hoặc lỗi đọc -> false.
     */
    boolean isSourceInactive();
}
