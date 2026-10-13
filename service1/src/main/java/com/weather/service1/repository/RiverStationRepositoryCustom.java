package com.weather.service1.repository;

import com.weather.service1.model.RiverStation;

import java.util.List;

/** Upsert từng trường trên river_stations (thông tin trạm và ngưỡng ghi riêng, không đè lên nhau). */
public interface RiverStationRepositoryCustom {

    /**
     * Thông tin trạm theo cấu hình trong một bulk không thứ tự: $set name, river, provinceCode, location, referenceDischarge,
     * updatedAt (upsert); không đụng tới thresholds. Danh sách rỗng thì không gọi DB.
     */
    void upsertInfo(List<RiverStation> stations);

    /** $set thresholds của một trạm (không tạo trạm mới). */
    void setThresholds(String stationId, RiverStation.Thresholds thresholds);
}
