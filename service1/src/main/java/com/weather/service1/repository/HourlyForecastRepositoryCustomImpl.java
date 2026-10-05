package com.weather.service1.repository;

import com.weather.service1.model.HourlyForecast;
import com.weather.service1.repository.support.BulkResult;
import com.weather.service1.repository.support.BulkWriteSupport;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOptions;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.data.mongodb.core.aggregation.Aggregation.group;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.match;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.newAggregation;
import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class HourlyForecastRepositoryCustomImpl implements HourlyForecastRepositoryCustom {

    /** allowDiskUse = true giữ đúng mặc định của server (xem WeatherGridDataRepository.findLatestPerGridSince). */
    private static final AggregationOptions OPTIONS = AggregationOptions.builder().allowDiskUse(true).build();

    private final MongoTemplate mongoTemplate;

    @Override
    public BulkResult upsertAll(List<HourlyForecast> forecasts) {
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, HourlyForecast.class);
        List<String> ids = new ArrayList<>(forecasts.size());
        for (HourlyForecast f : forecasts) {
            Query key = query(where("regionCode").is(f.getRegionCode())
                    .and("forecastTime").is(f.getForecastTime())
                    .and("issuedAt").is(f.getIssuedAt())
                    .and("sourceType").is(f.getSourceType())
                    .and("sourceCode").is(f.getSourceCode()));
            ops.upsert(key, new Update().set("metrics", f.getMetrics()).setOnInsert("createdAt", f.getCreatedAt()));
            ids.add(f.getRegionCode() + "@" + f.getForecastTime());
        }
        return BulkWriteSupport.execute(ops, ids);
    }

    @Override
    public List<HourlyForecast> findLatestIssuance(String sourceType, String sourceCode, Collection<String> regionCodes,
                                                   Instant from, Instant to) {
        if (regionCodes.isEmpty()) {
            return List.of();
        }
        Aggregation latest = newAggregation(
                match(source(sourceType, sourceCode).and("regionCode").in(regionCodes)),
                group("regionCode").max("issuedAt").as("issuedAt")).withOptions(OPTIONS);
        List<Criteria> issuances = new ArrayList<>();
        for (Document d : mongoTemplate.aggregate(latest, HourlyForecast.class, Document.class)) {
            issuances.add(where("regionCode").is(d.getString("_id")).and("issuedAt").is(d.getDate("issuedAt")));
        }
        if (issuances.isEmpty()) {
            return List.of();
        }
        Query q = query(source(sourceType, sourceCode).and("forecastTime").gte(from).lt(to)
                .orOperator(issuances.toArray(new Criteria[0])))
                .with(Sort.by("regionCode", "forecastTime"));
        q.fields().include("regionCode", "forecastTime", "issuedAt", "metrics").exclude("_id");
        return mongoTemplate.find(q, HourlyForecast.class);
    }

    @Override
    public long deleteOlderIssuances(String sourceType, String sourceCode, int keep) {
        Aggregation distinct = newAggregation(
                match(source(sourceType, sourceCode)),
                group("regionCode", "issuedAt")).withOptions(OPTIONS);
        Map<String, List<Date>> byRegion = new LinkedHashMap<>();
        for (Document d : mongoTemplate.aggregate(distinct, HourlyForecast.class, Document.class)) {
            Document id = d.get("_id", Document.class);
            byRegion.computeIfAbsent(id.getString("regionCode"), k -> new ArrayList<>()).add(id.getDate("issuedAt"));
        }
        int kept = Math.max(1, keep);
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, HourlyForecast.class);
        boolean any = false;
        for (Map.Entry<String, List<Date>> e : byRegion.entrySet()) {
            List<Date> issued = e.getValue();
            if (issued.size() <= kept) {
                continue;
            }
            issued.sort(Comparator.reverseOrder());
            Date oldestKept = issued.get(kept - 1);
            ops.remove(query(source(sourceType, sourceCode).and("regionCode").is(e.getKey()).and("issuedAt").lt(oldestKept)));
            any = true;
        }
        return any ? ops.execute().getDeletedCount() : 0;
    }

    private static Criteria source(String sourceType, String sourceCode) {
        return where("sourceType").is(sourceType).and("sourceCode").is(sourceCode);
    }
}
