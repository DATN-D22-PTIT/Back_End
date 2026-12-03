package com.weather.service1.constant;

/** Tên các collection MongoDB mà service1 đọc / ghi (theo hợp đồng chung mo_ta_db_update). */
public final class MongoCollections {

    public static final String ADMINISTRATIVE_BOUNDARIES = "administrative_boundaries";
    public static final String LANDMARKS = "landmarks";
    public static final String GRID_POINTS = "grid_points";
    /** Collection time-series (meta.gridId, observedAt). */
    public static final String WEATHER_GRID_DATA = "weather_grid_data";
    public static final String REGION_WEATHER_CURRENT = "region_weather_current";
    public static final String RAW_WEATHER_INGESTIONS = "raw_weather_ingestions";
    public static final String WEATHER_DATA_SOURCES = "weather_data_sources";
    public static final String WEATHER_LAYER_CONFIGS = "weather_layer_configs";
    public static final String USER_LOCATION_CONTEXTS = "user_location_contexts";
    /** Khóa job dùng chung giữa các instance (TTL index trên createdAt). */
    public static final String JOB_LOCKS = "job_locks";
    /**
     * Tùy chọn người dùng (_id = userId); service1 chỉ ghi watchedRegionCodes, commuteWindows, notifications, defaultRegionCode,
     * updatedAt.
     */
    public static final String USER_PREFERENCES = "user_preferences";
    /** Dự báo 48 giờ theo giờ của điểm lưới + điểm tỉnh (một bản ghi một điểm một giờ, TTL theo time). */
    public static final String WEATHER_GRID_FORECAST = "weather_grid_forecast";
    /** Dự báo biển (Open-Meteo Marine) của điểm ngoài khơi / điểm biển, _id = mã điểm. */
    public static final String MARINE_FORECASTS = "marine_forecasts";
    /** Bão / áp thấp nhiệt đới (GDACS), _id = eventid của GDACS. */
    public static final String TROPICAL_CYCLONES = "tropical_cyclones";
    /** Bài báo điện tử về thời tiết đọc từ RSS (tiêu đề, mô tả, ảnh, đường dẫn), TTL theo publishedAt. */
    public static final String NEWS_ARTICLES = "news_articles";
    /** Trạm sông (GloFAS) và ngưỡng lưu lượng P50 / P90 / P98, _id = mã trạm. */
    public static final String RIVER_STATIONS = "river_stations";
    /** Lưu lượng sông theo ngày (7 ngày qua + 30 ngày tới) của từng trạm, _id = mã trạm. */
    public static final String RIVER_DISCHARGE = "river_discharge";
    /** Sự kiện thông báo dùng chung (cảnh báo của một tỉnh, mưa giờ đi làm, bản tin sáng, thông báo hệ thống). */
    public static final String NOTIFICATION_EVENTS = "notification_events";
    /** Thông báo của từng người dùng (userId + eventId unique; đã đọc, đã xóa). */
    public static final String USER_NOTIFICATIONS = "user_notifications";
    /** Thiết bị nhận thông báo đẩy (FCM token unique, userId, nền tảng, ngôn ngữ; TTL theo lastSeenAt). */
    public static final String USER_DEVICES = "user_devices";
    /** Bật / tắt từng loại thông báo của người dùng (kênh IN_APP). */
    public static final String NOTIFICATION_SETTINGS = "notification_settings";

    private MongoCollections() {
    }
}
