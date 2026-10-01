package com.weather.service1.repository;

import com.weather.service1.model.WeatherGridData;

import java.util.List;

/** Ghi hàng loạt weather_grid_data. */
public interface WeatherGridDataRepositoryCustom {

    /** Thêm mới các bản ghi trong một bulk không thứ tự (như insertMany ordered=false); lỗi được ném ra. */
    void insertAll(List<WeatherGridData> records);
}
