package com.weather.service1.repository;

import com.weather.service1.model.TropicalCyclone;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class TropicalCycloneRepositoryCustomImpl implements TropicalCycloneRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void replaceAll(List<TropicalCyclone> storms) {
        if (storms.isEmpty()) {
            return;
        }
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, TropicalCyclone.class);
        for (TropicalCyclone s : storms) {
            ops.replaceOne(query(where("_id").is(s.getId())), s, FindAndReplaceOptions.options().upsert());
        }
        ops.execute();
    }

    @Override
    public long deactivateExcept(Collection<String> currentIds, Instant fetchedAt) {
        return mongoTemplate.updateMulti(query(where("active").is(true).and("_id").nin(currentIds)),
                new Update().set("active", false).set("affectsVietnam", false).set("fetchedAt", fetchedAt),
                TropicalCyclone.class).getModifiedCount();
    }
}
