package com.weather.service1.repository;

import com.weather.service1.model.MarineForecast;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndReplaceOptions;
import org.springframework.data.mongodb.core.MongoTemplate;

import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class MarineForecastRepositoryCustomImpl implements MarineForecastRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void replaceAll(List<MarineForecast> forecasts) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, MarineForecast.class);
        for (MarineForecast f : forecasts) {
            ops.replaceOne(query(where("_id").is(f.getId())), f, FindAndReplaceOptions.options().upsert());
        }
        ops.execute();
    }
}
