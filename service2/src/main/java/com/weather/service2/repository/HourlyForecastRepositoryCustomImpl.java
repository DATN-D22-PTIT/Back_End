package com.weather.service2.repository;

import com.weather.service2.model.HourlyForecast;
import com.weather.service2.repository.support.BulkResult;
import com.weather.service2.repository.support.BulkWriteSupport;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class HourlyForecastRepositoryCustomImpl implements HourlyForecastRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public BulkResult upsertAll(List<HourlyForecast> forecasts) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, HourlyForecast.class);
        List<String> ids = new ArrayList<>();
        for (HourlyForecast f : forecasts) {
            Query key = query(where("regionCode").is(f.getRegionCode())
                    .and("forecastTime").is(f.getForecastTime())
                    .and("issuedAt").is(f.getIssuedAt())
                    .and("sourceType").is(f.getSourceType())
                    .and("sourceCode").is(f.getSourceCode())
                    .and("modelVersionId").is(f.getModelVersionId()));
            Update update = new Update()
                    .set("metrics", f.getMetrics())
                    .set("metricsVersion", f.getMetricsVersion())
                    .set("createdAt", f.getCreatedAt());
            ops.upsert(key, update);
            ids.add(f.getRegionCode() + '|' + f.getForecastTime() + '|' + f.getIssuedAt());
        }
        return BulkWriteSupport.execute(ops, ids);
    }

    @Override
    public Optional<LatestIssue> latestIssue(String regionCode, String sourceType, String sourceCode) {
        Query q = query(where("regionCode").is(regionCode)
                .and("sourceType").is(sourceType)
                .and("sourceCode").is(sourceCode))
                .with(Sort.by(Sort.Direction.DESC, "issuedAt")).limit(1);
        q.fields().include("issuedAt").include("metricsVersion");
        HourlyForecast one = mongoTemplate.findOne(q, HourlyForecast.class);
        return one == null || one.getIssuedAt() == null ? Optional.empty()
                : Optional.of(new LatestIssue(one.getIssuedAt(), one.getMetricsVersion()));
    }

    @Override
    public long deleteOlderThan(String regionCode, String sourceType, String sourceCode, Instant before) {
        Query q = query(where("regionCode").is(regionCode)
                .and("sourceType").is(sourceType)
                .and("sourceCode").is(sourceCode)
                .and("issuedAt").lt(before));
        return mongoTemplate.remove(q, HourlyForecast.class).getDeletedCount();
    }
}
