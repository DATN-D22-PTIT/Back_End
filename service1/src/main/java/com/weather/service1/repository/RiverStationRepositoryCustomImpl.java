package com.weather.service1.repository;

import com.weather.service1.model.RiverStation;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class RiverStationRepositoryCustomImpl implements RiverStationRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void upsertInfo(List<RiverStation> stations) {
        if (stations.isEmpty()) {
            return;
        }
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, RiverStation.class);
        for (RiverStation s : stations) {
            ops.upsert(query(where("_id").is(s.getId())), new Update()
                    .set("name", s.getName())
                    .set("river", s.getRiver())
                    .set("provinceCode", s.getProvinceCode())
                    .set("location", s.getLocation())
                    .set("referenceDischarge", s.getReferenceDischarge())
                    .set("updatedAt", s.getUpdatedAt()));
        }
        ops.execute();
    }

    @Override
    public void setThresholds(String stationId, RiverStation.Thresholds thresholds) {
        mongoTemplate.updateFirst(query(where("_id").is(stationId)), new Update().set("thresholds", thresholds), RiverStation.class);
    }
}
