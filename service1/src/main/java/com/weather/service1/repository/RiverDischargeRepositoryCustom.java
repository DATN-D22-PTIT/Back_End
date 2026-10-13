package com.weather.service1.repository;

import com.weather.service1.model.RiverDischarge;

import java.util.List;

/** Ghi hàng loạt river_discharge. */
public interface RiverDischargeRepositoryCustom {

    /** Ghi đè (replace, upsert theo _id) lưu lượng của các trạm trong một bulk có thứ tự; danh sách rỗng thì không gọi DB. */
    void replaceAll(List<RiverDischarge> records);
}
