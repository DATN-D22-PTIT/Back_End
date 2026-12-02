package com.weather.chatbot.constant;

/** Các nhóm ý định mà trợ lý AI hỗ trợ định tuyến sang công cụ thật. */
public final class IntentTypes {

    public static final String WEATHER_CURRENT = "WEATHER_CURRENT";
    public static final String WEATHER_FORECAST_HOURLY = "WEATHER_FORECAST_HOURLY";
    public static final String WEATHER_FORECAST_DAILY = "WEATHER_FORECAST_DAILY";
    public static final String WEATHER_COMPARE_YESTERDAY = "WEATHER_COMPARE_YESTERDAY";
    public static final String AIR_QUALITY = "AIR_QUALITY";
    public static final String ADVISORIES = "ADVISORIES";
    public static final String STORMS = "STORMS";
    public static final String FLOODS = "FLOODS";
    public static final String SIMULATION_PROPOSE = "SIMULATION_PROPOSE";
    public static final String SIMULATION_EXPLAIN = "SIMULATION_EXPLAIN";
    public static final String GENERAL_HELP = "GENERAL_HELP";

    private IntentTypes() {
    }
}
