package com.weather.service1.repository;

import com.weather.service1.model.RiverStation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Collection;

/** Truy cập river_stations (_id = mã trạm). */
public interface RiverStationRepository extends MongoRepository<RiverStation, String>, RiverStationRepositoryCustom {

    /** Xóa trạm không còn trong cấu hình. */
    void deleteByIdNotIn(Collection<String> ids);
}
