package com.weather.service1.repository;

import com.weather.service1.model.RegionWeatherCurrent;

import java.util.List;

/** Ghi hàng loạt region_weather_current. */
public interface RegionWeatherCurrentRepositoryCustom {

    /** Ghi đè (replace, upsert theo _id) thời tiết các vùng trong một bulk có thứ tự; lỗi (kể cả danh sách rỗng) được ném ra. */
    void replaceAll(List<RegionWeatherCurrent> regions);
}
