package com.weather.service1.repository;

import com.weather.service1.model.RegionWeatherCurrent;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class RegionWeatherCurrentRepositoryCustomImpl implements RegionWeatherCurrentRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void replaceAll(List<RegionWeatherCurrent> regions) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, RegionWeatherCurrent.class);
        for (RegionWeatherCurrent r : regions) {
            ops.replaceOne(query(where("_id").is(r.getId())), r, FindAndReplaceOptions.options().upsert());
        }
        ops.execute();
    }
}
