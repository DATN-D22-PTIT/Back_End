package com.weather.simulation.repository;

import com.weather.simulation.model.WeatherDataSource;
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
    public boolean updateAdminFields(WeatherDataSource source, Instant now) {
        Update u = new Update()
                .set("name", source.getName())
                .set("type", source.getType())
                .set("connectionMethod", source.getConnectionMethod())
                .set("endpointUrl", source.getEndpointUrl())
                .set("coverageArea", source.getCoverageArea())
                .set("config", source.getConfig())
                .set("updatedAt", now);
        return mongoTemplate.updateFirst(query(where("_id").is(source.getId())), u, WeatherDataSource.class)
                .getMatchedCount() > 0;
    }

    @Override
    public boolean updateStatus(String code, String status, Instant now) {
        Update u = new Update().set("status", status).set("updatedAt", now);
        return mongoTemplate.updateFirst(query(where("_id").is(code)), u, WeatherDataSource.class).getMatchedCount() > 0;
    }
}
