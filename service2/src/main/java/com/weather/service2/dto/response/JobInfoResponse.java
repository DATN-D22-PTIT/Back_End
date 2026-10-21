package com.weather.service2.dto.response;

/**
 * Một job đồng bộ mà service2 chạy được (GET /internal/jobs).
 *
 * @param sourceCode mã nguồn trong weather_data_sources (vd. OPEN_METEO_ARCHIVE)
 * @param jobName    tên job (tiền tố khóa job_locks, vd. forecast-observation)
 * @param cron       biểu thức cron lịch chạy (6 trường của Spring, múi giờ app.forecast.timezone)
 */
public record JobInfoResponse(String sourceCode, String jobName, String cron) {
}
