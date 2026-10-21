package com.weather.service2.constant;

/** Tên job định kỳ của service2 (tiền tố _id trong job_locks, khác tên job của service1). */
public final class ForecastJobs {

    /** Nạp quan trắc Open-Meteo Archive vào observed_weather_history. */
    public static final String OBSERVATION = "forecast-observation";

    /**
     * Hậu tố khóa lượt chạy thủ công (POST /internal/jobs/{sourceCode}/run): khóa job_locks
     * {@code <job>:MANUAL:<mốc>} chặn chạy thủ công lặp lại trong app.jobs.manual-cooldown trên mọi instance.
     */
    public static final String MANUAL_SUFFIX = ":MANUAL";

    /** Tên "job" trong raw_weather_ingestions.content của các lượt nạp dự báo theo yêu cầu (gộp theo cửa sổ). */
    public static final String FORECAST_REFRESH = "forecast-refresh";

    private ForecastJobs() {
    }
}
