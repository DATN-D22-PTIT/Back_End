package com.weather.service2.constant;

/** Tên collection MongoDB mà service2 dùng (weather_db dùng chung theo hợp đồng, xem database/mongodb/02_init_weather_db.js). */
public final class MongoCollections {

    public static final String ADMINISTRATIVE_BOUNDARIES = "administrative_boundaries";
    public static final String HOURLY_FORECASTS = "hourly_forecasts";
    public static final String DAILY_FORECASTS = "daily_forecasts";
    /** Chuỗi dự báo giờ của từng lượt phát hành cho tỉnh, giữ lâu dài làm dữ liệu huấn luyện / đánh giá AI. */
    public static final String FORECAST_ARCHIVE = "forecast_archive";
    public static final String OBSERVED_WEATHER_HISTORY = "observed_weather_history";
    public static final String USER_SEARCH_HISTORIES = "user_search_histories";
    public static final String USER_PREFERENCES = "user_preferences";
    public static final String AI_MODEL_VERSIONS = "ai_model_versions";
    public static final String JOB_LOCKS = "job_locks";
    /** Nhật ký từng lượt thu thập dữ liệu (dùng chung với service1). */
    public static final String RAW_WEATHER_INGESTIONS = "raw_weather_ingestions";
    /** Danh mục nguồn dữ liệu (_id = mã nguồn, dùng chung với service1 / simulation-service). */
    public static final String WEATHER_DATA_SOURCES = "weather_data_sources";

    private MongoCollections() {
    }
}
