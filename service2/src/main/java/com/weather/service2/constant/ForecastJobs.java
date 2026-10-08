package com.weather.service2.constant;

/** Tên job định kỳ của service2 (tiền tố _id trong job_locks, khác tên job của service1). */
public final class ForecastJobs {

    /** Nạp quan trắc Open-Meteo Archive vào observed_weather_history. */
    public static final String OBSERVATION = "forecast-observation";

    private ForecastJobs() {
    }
}
