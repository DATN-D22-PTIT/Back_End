package com.weather.service1.repository;

import com.weather.service1.model.WeatherLayerConfig;
import com.weather.service1.repository.support.BulkResult;
import com.weather.service1.repository.support.BulkWriteSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.util.ArrayList;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class WeatherLayerConfigRepositoryCustomImpl implements WeatherLayerConfigRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public BulkResult insertMissing(List<WeatherLayerConfig> configs) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, WeatherLayerConfig.class);
        List<String> ids = new ArrayList<>();
        for (WeatherLayerConfig c : configs) {
            Update update = new Update()
                    .setOnInsert("displayName", c.getDisplayName())
                    .setOnInsert("metricField", c.getMetricField())
                    .setOnInsert("unit", c.getUnit())
                    .setOnInsert("stops", c.getStops())
                    .setOnInsert("ticks", c.getTicks())
                    .setOnInsert("sortOrder", c.getSortOrder())
                    .setOnInsert("active", c.getActive())
                    .setOnInsert("updatedAt", c.getUpdatedAt());
            ops.upsert(query(where("_id").is(c.getId())), update);
            ids.add(c.getId());
        }
        return BulkWriteSupport.execute(ops, ids);
    }
}
