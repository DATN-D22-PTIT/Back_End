package com.weather.service2.constant;

/** Nguồn / loại bản ghi dự báo (khớp validator hourly_forecasts / daily_forecasts). */
public final class ForecastSources {

    public static final String AI_MODEL = "AI_MODEL";
    public static final String EXTERNAL_API = "EXTERNAL_API";

    /** Mã nguồn Open-Meteo dự báo (weather_data_sources._id, service1 quản lý trạng thái). */
    public static final String OPEN_METEO = "OPEN_METEO";

    /**
     * Mã nguồn Open-Meteo Historical (ERA5, weather_data_sources._id): job quan trắc của service2 ghi meta.sourceCode này vào
     * observed_weather_history (bản ghi cũ mang OPEN_METEO vẫn được đọc bình thường) và cập nhật trạng thái nguồn.
     */
    public static final String OPEN_METEO_ARCHIVE = "OPEN_METEO_ARCHIVE";

    /** Độ chi tiết của quan trắc trong observed_weather_history.meta.granularity. */
    public static final String GRANULARITY_HOURLY = "HOURLY";

    private ForecastSources() {
    }
}
