package com.weather.service1.repository;

import com.weather.service1.model.WeatherGridForecast;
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
public class WeatherGridForecastRepositoryCustomImpl implements WeatherGridForecastRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public BulkResult upsertAll(List<WeatherGridForecast> records) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, WeatherGridForecast.class);
        List<String> ids = new ArrayList<>(records.size());
        for (WeatherGridForecast r : records) {
            ops.replaceOne(query(where("pointId").is(r.getPointId()).and("time").is(r.getTime())), r,
                    FindAndReplaceOptions.options().upsert());
            ids.add(r.getPointId() + "@" + r.getTime());
        }
        return BulkWriteSupport.execute(ops, ids);
    }
}
