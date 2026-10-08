package com.weather.service1.repository;

import com.weather.service1.model.MarineForecast;

import java.util.List;

/** Ghi hàng loạt marine_forecasts. */
public interface MarineForecastRepositoryCustom {

    /** Ghi đè (replace, upsert theo _id) dự báo của các điểm trong một bulk có thứ tự; lỗi được ném ra. Danh sách phải khác rỗng. */
    void replaceAll(List<MarineForecast> forecasts);
}
