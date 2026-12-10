package com.weather.simulation.constant;

import java.time.ZoneId;

/** Ngưỡng khí tượng có văn bản nguồn (docs/tieu-chuan-khi-tuong.md). */
public final class MeteoStandards {

    /** Rét hại: nhiệt độ không khí trung bình ngày dưới 13 °C (QĐ 18/2021/QĐ-TTg, Điều 5 khoản 18). */
    public static final double SEVERE_COLD_DAILY_MEAN = 13.0;

    /** Ngày tính theo giờ Việt Nam. */
    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private MeteoStandards() {
    }
}
