package com.weather.service2.constant;

/** Tên collection MongoDB mà service2 dùng (weather_db dùng chung theo hợp đồng, xem database/mongodb/02_init_weather_db.js). */
public final class MongoCollections {

    public static final String ADMINISTRATIVE_BOUNDARIES = "administrative_boundaries";
    public static final String HOURLY_FORECASTS = "hourly_forecasts";
    public static final String DAILY_FORECASTS = "daily_forecasts";
    public static final String OBSERVED_WEATHER_HISTORY = "observed_weather_history";
    public static final String USER_SEARCH_HISTORIES = "user_search_histories";
    public static final String USER_PREFERENCES = "user_preferences";
    public static final String AI_MODEL_VERSIONS = "ai_model_versions";
    public static final String JOB_LOCKS = "job_locks";

    private MongoCollections() {
    }
}
