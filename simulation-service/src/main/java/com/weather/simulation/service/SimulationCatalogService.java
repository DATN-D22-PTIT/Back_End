package com.weather.simulation.service;

import com.weather.simulation.dto.response.ClimateZoneResponse;
import com.weather.simulation.dto.response.SimulationLimitsResponse;
import com.weather.simulation.dto.response.SimulationParamResponse;

import java.util.List;

/** Danh mục cấu hình mô phỏng cho FE: tham số điều chỉnh, giới hạn kịch bản, vùng khí hậu (UC3.1, UC3.2). */
public interface SimulationCatalogService {

    /** Tham số điều chỉnh được (khóa, đơn vị, DELTA / PERCENT, khoảng, bước, mặc định) từ app.simulation.params. */
    List<SimulationParamResponse> params();

    /** Giới hạn kịch bản (số giờ, số ngày lùi / tới, số tỉnh) từ app.simulation.limits. */
    SimulationLimitsResponse limits();

    /** Các vùng khí hậu (meteorological_zones) sắp theo mã, kèm mã tỉnh thành viên. */
    List<ClimateZoneResponse> zones();
}
