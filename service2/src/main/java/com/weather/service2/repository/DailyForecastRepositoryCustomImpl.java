package com.weather.service2.repository;

import com.weather.service2.model.DailyForecast;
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
public class DailyForecastRepositoryCustomImpl implements DailyForecastRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public BulkResult upsertAll(List<DailyForecast> forecasts) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, DailyForecast.class);
        List<String> ids = new ArrayList<>();
        for (DailyForecast f : forecasts) {
            Query key = query(where("regionCode").is(f.getRegionCode())
                    .and("forecastDate").is(f.getForecastDate())
                    .and("issuedAt").is(f.getIssuedAt())
                    .and("sourceType").is(f.getSourceType())
                    .and("sourceCode").is(f.getSourceCode())
                    .and("modelVersionId").is(f.getModelVersionId()));
            Update update = new Update()
                    .set("metrics", f.getMetrics())
                    .set("metricsVersion", f.getMetricsVersion())
                    .set("createdAt", f.getCreatedAt());
            ops.upsert(key, update);
            ids.add(f.getRegionCode() + '|' + f.getForecastDate() + '|' + f.getIssuedAt());
        }
        return BulkWriteSupport.execute(ops, ids);
    }

    @Override
    public Optional<Instant> latestIssuedAt(String regionCode, String sourceType, String sourceCode) {
        Query q = query(where("regionCode").is(regionCode)
                .and("sourceType").is(sourceType)
                .and("sourceCode").is(sourceCode))
                .with(Sort.by(Sort.Direction.DESC, "issuedAt")).limit(1);
        q.fields().include("issuedAt");
        DailyForecast one = mongoTemplate.findOne(q, DailyForecast.class);
        return one == null ? Optional.empty() : Optional.ofNullable(one.getIssuedAt());
    }

    @Override
    public long deleteOlderThan(String regionCode, String sourceType, String sourceCode, Instant before) {
        Query q = query(where("regionCode").is(regionCode)
                .and("sourceType").is(sourceType)
                .and("sourceCode").is(sourceCode)
                .and("issuedAt").lt(before));
        return mongoTemplate.remove(q, DailyForecast.class).getDeletedCount();
    }
}
