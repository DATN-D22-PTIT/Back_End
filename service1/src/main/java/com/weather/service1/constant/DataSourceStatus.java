package com.weather.service1.constant;

/** Trạng thái nguồn dữ liệu (weather_data_sources.status, khớp validator của database/mongodb/02_init_weather_db.js). */
public final class DataSourceStatus {

    /** Đang dùng: lượt thu thập gần nhất thành công. */
    public static final String ACTIVE = "ACTIVE";
    /** Quản trị viên tắt: job định kỳ bỏ qua nguồn này, job không bao giờ tự đổi sang trạng thái khác. */
    public static final String INACTIVE = "INACTIVE";
    /** Lượt thu thập gần nhất lỗi. */
    public static final String ERROR = "ERROR";

    private DataSourceStatus() {
    }
}
