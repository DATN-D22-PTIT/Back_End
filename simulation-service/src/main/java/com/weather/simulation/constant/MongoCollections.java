package com.weather.simulation.constant;

/**
 * Tên collection MongoDB mà simulation-service dùng (weather_db dùng chung theo hợp đồng, xem
 * database/mongodb/02_init_weather_db.js). Chỉ đọc: administrative_boundaries, hourly_forecasts, forecast_archive,
 * observed_weather_history, raw_weather_ingestions. Đọc / ghi: các collection còn lại.
 */
public final class MongoCollections {

    public static final String ADMINISTRATIVE_BOUNDARIES = "administrative_boundaries";
    public static final String METEOROLOGICAL_ZONES = "meteorological_zones";
    public static final String HOURLY_FORECASTS = "hourly_forecasts";
    public static final String FORECAST_ARCHIVE = "forecast_archive";
    public static final String OBSERVED_WEATHER_HISTORY = "observed_weather_history";
    public static final String SIMULATION_SCENARIOS = "simulation_scenarios";
    public static final String SIMULATION_SESSIONS = "simulation_sessions";
    public static final String SIMULATION_RESULTS = "simulation_results";
    public static final String SIMULATION_EVALUATIONS = "simulation_evaluations";
    public static final String AI_MODEL_VERSIONS = "ai_model_versions";
    public static final String WEATHER_DATA_SOURCES = "weather_data_sources";
    public static final String RAW_WEATHER_INGESTIONS = "raw_weather_ingestions";
    public static final String EXPORT_JOBS = "export_jobs";

    private MongoCollections() {
    }
}
