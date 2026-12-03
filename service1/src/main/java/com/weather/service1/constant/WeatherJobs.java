package com.weather.service1.constant;

/** Tên job nạp thời tiết: khóa job_locks và trường content.job của raw_weather_ingestions. */
public final class WeatherJobs {

    public static final String PROVINCE_CURRENT = "PROVINCE_CURRENT";
    /** Dự báo 48 giờ của lưới + điểm tỉnh (thay job lưới "hiện tại" mỗi giờ trước đây). */
    public static final String GRID_FORECAST = "GRID_FORECAST";
    /** Dự báo biển (sóng, nhiệt độ nước, dòng chảy, mực nước). */
    public static final String MARINE_FORECAST = "MARINE_FORECAST";
    /** Bão / áp thấp nhiệt đới từ GDACS. */
    public static final String STORM_TRACKS = "STORM_TRACKS";
    /** Lưu lượng sông hằng ngày (GloFAS). */
    public static final String FLOOD_DISCHARGE = "FLOOD_DISCHARGE";
    /** Tính ngưỡng P50 / P90 / P98 từ 3 năm lưu lượng của các trạm còn thiếu (rải lượt gọi). */
    public static final String FLOOD_THRESHOLDS = "FLOOD_THRESHOLDS";
    /** Làm mới cảnh báo 48 giờ tới của 34 tỉnh từ dự báo theo giờ của service2. */
    public static final String ADVISORY_REFRESH = "ADVISORY_REFRESH";
    /** Bản tin sáng (thông báo DAILY_SUMMARY) cho người dùng bật loại này. */
    public static final String NOTIFICATION_DAILY_SUMMARY = "NOTIFICATION_DAILY_SUMMARY";
    /** Đọc RSS tin thời tiết của báo điện tử. */
    public static final String WEATHER_NEWS = "WEATHER_NEWS";

    private WeatherJobs() {
    }
}
