package com.weather.service1.repository;

import com.weather.service1.model.UserLocationContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class UserLocationContextRepositoryCustomImpl implements UserLocationContextRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void upsertLatest(UserLocationContext c) {
        Query filter = c.getUserId() != null
                ? query(where("userId").is(c.getUserId()))
                : query(where("userId").is(null).and("sessionId").is(c.getSessionId()));
        Update update = new Update()
                .set("userId", c.getUserId())
                .set("sessionId", c.getSessionId())
                .set("regionCode", c.getRegionCode())
                .set("communeCode", c.getCommuneCode())
                .set("displayName", c.getDisplayName())
                .set("location", c.getLocation())
                .set("accuracyMeters", c.getAccuracyMeters())
                .set("source", c.getSource())
                .set("updatedAt", c.getUpdatedAt())
                .setOnInsert("createdAt", c.getCreatedAt());
        mongoTemplate.upsert(filter, update, UserLocationContext.class);
    }
}
