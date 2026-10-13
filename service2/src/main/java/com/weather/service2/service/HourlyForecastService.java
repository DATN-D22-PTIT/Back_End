package com.weather.service2.service;

import com.weather.service2.dto.response.HourlyForecastResponse;

/** UC2.3: xem dự báo theo giờ trong ngày. */
public interface HourlyForecastService {

    HourlyForecastResponse hourly(String locationId, String date, Integer hours);
}
