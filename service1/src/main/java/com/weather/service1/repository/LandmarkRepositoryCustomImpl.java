package com.weather.service1.repository;

import com.weather.service1.model.Landmark;
import com.weather.service1.repository.support.BulkResult;
import com.weather.service1.repository.support.BulkWriteSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.ArrayList;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class LandmarkRepositoryCustomImpl implements LandmarkRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public BulkResult replaceAll(List<Landmark> landmarks) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, Landmark.class);
        List<String> ids = new ArrayList<>();
        for (Landmark l : landmarks) {
            ops.replaceOne(query(where("_id").is(l.getId())), l, FindAndReplaceOptions.options().upsert());
            ids.add(l.getId());
        }
        return BulkWriteSupport.execute(ops, ids);
    }
}
