package com.weather.service1.repository;

import com.weather.service1.model.RiverDischarge;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class RiverDischargeRepositoryCustomImpl implements RiverDischargeRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void replaceAll(List<RiverDischarge> records) {
        if (records.isEmpty()) {
            return;
        }
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, RiverDischarge.class);
        for (RiverDischarge r : records) {
            ops.replaceOne(query(where("_id").is(r.getId())), r, FindAndReplaceOptions.options().upsert());
        }
        ops.execute();
    }
}
