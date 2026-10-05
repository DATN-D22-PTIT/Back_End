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
    /** Dự báo theo giờ (service1 ghi bản Open-Meteo của 34 tỉnh; unique ux_hourly_forecast). */
    public static final String HOURLY_FORECASTS = "hourly_forecasts";
    /** Tùy chọn người dùng (_id = userId); service1 chỉ ghi watchedRegionCodes, commuteWindows, updatedAt. */
    public static final String USER_PREFERENCES = "user_preferences";

    private MongoCollections() {
    }
}
