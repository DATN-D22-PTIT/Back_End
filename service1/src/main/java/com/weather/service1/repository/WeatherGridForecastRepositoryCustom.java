package com.weather.service1.repository;

import com.weather.service1.model.WeatherGridForecast;
import com.weather.service1.repository.support.BulkResult;

import java.util.List;

/** Ghi hàng loạt weather_grid_forecast. */
public interface WeatherGridForecastRepositoryCustom {

    /**
     * Ghi đè (replace, upsert theo pointId + time) các giờ dự báo trong một bulk không thứ tự (giữ _id của bản ghi đã có).
     * Bản ghi bị MongoDB từ chối chỉ được ghi nhận vào kết quả.
     */
    BulkResult upsertAll(List<WeatherGridForecast> records);
}
