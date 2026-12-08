package com.weather.service1.model;

/**
 * Cấp xoáy thuận nhiệt đới theo cấp Beaufort của gió duy trì lớn nhất (ngưỡng ở app.storm.category.*): LOW (dưới cấp 6),
 * TROPICAL_DEPRESSION (áp thấp nhiệt đới, cấp 6-7), STORM (bão, từ cấp 8) theo QĐ 18/2021/QĐ-TTg. Không chia bão mạnh / rất
 * mạnh / siêu bão vì chưa kiểm chứng được bảng cấp của văn bản (docs/tieu-chuan-khi-tuong.md). Tính khi trả API, không lưu DB.
 */
public enum StormCategory {
    LOW,
    TROPICAL_DEPRESSION,
    STORM
}
