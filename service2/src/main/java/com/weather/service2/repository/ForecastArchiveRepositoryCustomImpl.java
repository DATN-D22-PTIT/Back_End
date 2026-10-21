package com.weather.service2.repository;

import com.weather.service2.model.ForecastArchive;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class ForecastArchiveRepositoryCustomImpl implements ForecastArchiveRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void upsert(ForecastArchive a) {
        Query key = query(where("regionCode").is(a.getRegionCode()).and("issuedAt").is(a.getIssuedAt()));
        Update update = new Update()
                .set("sourceType", a.getSourceType())
                .set("sourceCode", a.getSourceCode())
                .set("startTime", a.getStartTime())
                .set("stepHours", a.getStepHours())
                .set("leadHours", a.getLeadHours())
                .set("series", a.getSeries())
                .set("metricsVersion", a.getMetricsVersion())
                .setOnInsert("createdAt", a.getCreatedAt());
        mongoTemplate.upsert(key, update, ForecastArchive.class);
    }
}
