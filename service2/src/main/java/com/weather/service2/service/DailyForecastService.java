package com.weather.service2.service;

import com.weather.service2.dto.response.DailyForecastResponse;

/** UC2.4: xem dự báo 7 hoặc 10 ngày. */
public interface DailyForecastService {

    DailyForecastResponse daily(String locationId, Integer days);
}
