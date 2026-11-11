package com.weather.service2.service;

import com.weather.service2.dto.response.DailyForecastResponse;
import com.weather.service2.dto.response.HourlyForecastResponse;

/**
 * Lịch sử thời tiết đã xảy ra (quan trắc trong observed_weather_history, nguồn Open-Meteo Archive) cho mọi người dùng, kể cả
 * khách - dùng cho web và app mobile. Trả <b>cùng định dạng</b> với dự báo giờ / ngày để client dùng lại giao diện.
 * <p>
 * Khoảng ngày {@code from} / {@code to} (yyyy-MM-dd, theo giờ địa phương app.forecast.timezone), {@code to} không sau hôm nay.
 * Quan trắc chỉ nạp cho tỉnh: xã / phường dùng quan trắc của tỉnh cha (cảnh báo {@code PARENT_REGION_OBSERVATION}).
 */
public interface WeatherHistoryService {

    /**
     * Quan trắc theo giờ. Mặc định: cả ngày hôm qua; chỉ có {@code from} hoặc {@code to} thì lấy đúng ngày đó.
     * Tối đa app.forecast.history-hourly-max-days ngày; {@code isCurrent} luôn false, không có xác suất mưa / UV / tầm nhìn.
     *
     * @throws com.weather.commons.exception.AppException 400 forecast.location.required / forecast.date.invalid /
     *                                                    forecast.history.range.invalid / forecast.history.range.tooLarge,
     *                                                    404 forecast.location.notFound
     */
    HourlyForecastResponse hourly(String locationId, String from, String to);

    /**
     * Tổng hợp theo ngày từ quan trắc giờ (component/MetricsDerivation#observedDaily). Mặc định:
     * app.forecast.history-default-days ngày kết thúc hôm qua; tối đa app.forecast.history-max-days ngày. Ngày không có
     * quan trắc bị bỏ qua (meta.availableDays &lt; meta.requestedDays, cảnh báo HISTORY_PARTIAL; không có ngày nào: NO_DATA).
     */
    DailyForecastResponse daily(String locationId, String from, String to);
}
