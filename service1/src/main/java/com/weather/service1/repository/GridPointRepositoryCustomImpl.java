package com.weather.service1.repository;

import com.weather.service1.model.GridPoint;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class GridPointRepositoryCustomImpl implements GridPointRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void replaceAll(List<GridPoint> points) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, GridPoint.class);
        for (GridPoint p : points) {
            ops.replaceOne(query(where("_id").is(p.getId())), p, FindAndReplaceOptions.options().upsert());
        }
        ops.execute();
    }
}
