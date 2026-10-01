package com.weather.service1.repository;

import com.weather.service1.model.WeatherDataSource;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class WeatherDataSourceRepositoryCustomImpl implements WeatherDataSourceRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void insertIfAbsent(WeatherDataSource source) {
        Update update = new Update()
                .setOnInsert("name", source.getName())
                .setOnInsert("type", source.getType())
                .setOnInsert("connectionMethod", source.getConnectionMethod())
                .setOnInsert("endpointUrl", source.getEndpointUrl())
                .setOnInsert("coverageArea", source.getCoverageArea())
                .setOnInsert("createdAt", source.getCreatedAt())
                .setOnInsert("status", source.getStatus())
                .setOnInsert("lastSyncAt", source.getLastSyncAt())
                .setOnInsert("updatedAt", source.getUpdatedAt());
        mongoTemplate.upsert(query(where("_id").is(source.getId())), update, WeatherDataSource.class);
    }

    @Override
    public void updateSyncStatus(WeatherDataSource onInsert, String status, boolean synced, Instant now) {
        Update update = new Update().set("status", status).set("updatedAt", now);
        if (synced) {
            update.set("lastSyncAt", now);
        }
        update.setOnInsert("name", onInsert.getName())
                .setOnInsert("type", onInsert.getType())
                .setOnInsert("connectionMethod", onInsert.getConnectionMethod())
                .setOnInsert("endpointUrl", onInsert.getEndpointUrl())
                .setOnInsert("coverageArea", onInsert.getCoverageArea())
                .setOnInsert("createdAt", onInsert.getCreatedAt());
        mongoTemplate.upsert(query(where("_id").is(onInsert.getId())), update, WeatherDataSource.class);
    }
}
