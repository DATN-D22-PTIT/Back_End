package com.weather.service2.service;

import com.weather.service2.model.DailyForecastSnapshot;
import com.weather.service2.model.HourlyForecastSnapshot;

/** Ảnh chụp (cache) dự báo của một vùng, dựng từ DB khi cache thiếu. */
public interface ForecastSnapshotService {

    HourlyForecastSnapshot hourly(String regionCode);

    DailyForecastSnapshot daily(String regionCode);

    void refreshHourly(String regionCode);

    void refreshDaily(String regionCode);
}
