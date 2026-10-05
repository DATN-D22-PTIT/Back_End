package com.weather.service2.constant;

/** Nguồn / loại bản ghi dự báo (khớp validator hourly_forecasts / daily_forecasts). */
public final class ForecastSources {

    public static final String AI_MODEL = "AI_MODEL";
    public static final String EXTERNAL_API = "EXTERNAL_API";

    /** Mã nguồn Open-Meteo (weather_data_sources._id). */
    public static final String OPEN_METEO = "OPEN_METEO";

    /** Độ chi tiết của quan trắc trong observed_weather_history.meta.granularity. */
    public static final String GRANULARITY_HOURLY = "HOURLY";

    private ForecastSources() {
    }
}
