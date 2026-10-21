package com.weather.simulation.repository;

import com.weather.simulation.constant.DataConstants;
import com.weather.simulation.constant.MongoCollections;
import com.weather.simulation.model.RawWeatherIngestion;
import com.weather.simulation.repository.support.IngestionFilter;
import com.weather.simulation.repository.support.IngestionStats;
import com.weather.simulation.repository.support.LastIngestion;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class RawWeatherIngestionRepositoryCustomImpl implements RawWeatherIngestionRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public List<RawWeatherIngestion> findPage(IngestionFilter filter, long offset, int limit) {
        Query q = query(criteria(filter)).with(Sort.by(Sort.Direction.DESC, "collectedAt")).skip(offset).limit(limit);
        q.fields().exclude("content");
        return mongoTemplate.find(q, RawWeatherIngestion.class);
    }

    @Override
    public long count(IngestionFilter filter) {
        return mongoTemplate.count(query(criteria(filter)), RawWeatherIngestion.class);
    }

    @Override
    public IngestionStats summarize(Instant from, Instant to) {
        Document match = new Document();
        Document range = new Document();
        if (from != null) {
            range.append("$gte", Date.from(from));
        }
        if (to != null) {
            range.append("$lt", Date.from(to));
        }
        if (!range.isEmpty()) {
            match.append("collectedAt", range);
        }
        var collection = mongoTemplate.getCollection(MongoCollections.RAW_WEATHER_INGESTIONS);

        Map<String, Long> byStatus = new LinkedHashMap<>();
        long total = 0;
        for (Document d : collection.aggregate(List.of(
                new Document("$match", match),
                new Document("$group", new Document("_id", "$status").append("n", new Document("$sum", 1))),
                new Document("$sort", new Document("_id", 1))))) {
            long n = ((Number) d.get("n")).longValue();
            byStatus.put(String.valueOf(d.get("_id")), n);
            total += n;
        }

        List<IngestionStats.SourceStat> bySource = new ArrayList<>();
        Document failedExpr = new Document("$cond", List.of(
                new Document("$eq", List.of("$status", DataConstants.INGESTION_FAILED)), 1, 0));
        for (Document d : collection.aggregate(List.of(
                new Document("$match", match),
                new Document("$group", new Document("_id", "$sourceCode")
                        .append("total", new Document("$sum", 1))
                        .append("failed", new Document("$sum", failedExpr))
                        .append("last", new Document("$max", "$collectedAt"))),
                new Document("$sort", new Document("_id", 1))))) {
            Date last = d.getDate("last");
            bySource.add(new IngestionStats.SourceStat(String.valueOf(d.get("_id")),
                    ((Number) d.get("total")).longValue(), ((Number) d.get("failed")).longValue(),
                    last == null ? null : last.toInstant()));
        }
        return new IngestionStats(total, byStatus, bySource);
    }

    @Override
    public Map<String, LastIngestion> findLastBySource() {
        Map<String, LastIngestion> out = new LinkedHashMap<>();
        for (Document d : mongoTemplate.getCollection(MongoCollections.RAW_WEATHER_INGESTIONS).aggregate(List.of(
                new Document("$sort", new Document("collectedAt", -1)),
                new Document("$group", new Document("_id", "$sourceCode")
                        .append("collectedAt", new Document("$first", "$collectedAt"))
                        .append("status", new Document("$first", "$status")))))) {
            String code = String.valueOf(d.get("_id"));
            Date at = d.getDate("collectedAt");
            out.put(code, new LastIngestion(code, at == null ? null : at.toInstant(), d.getString("status")));
        }
        return out;
    }

    @Override
    public Stream<RawWeatherIngestion> stream(IngestionFilter filter, int limit) {
        Query q = query(criteria(filter)).with(Sort.by(Sort.Direction.DESC, "collectedAt")).limit(limit);
        q.fields().exclude("content");
        return mongoTemplate.stream(q, RawWeatherIngestion.class);
    }

    private static Criteria criteria(IngestionFilter f) {
        Criteria c = new Criteria();
        if (f == null) {
            return c;
        }
        if (f.from() != null || f.to() != null) {
            c = c.and("collectedAt");
            if (f.from() != null) {
                c.gte(f.from());
            }
            if (f.to() != null) {
                c.lt(f.to());
            }
        }
        if (f.regionCodes() != null && !f.regionCodes().isEmpty()) {
            c = c.and("regionCode").in(f.regionCodes());
        }
        if (f.sourceCode() != null) {
            c = c.and("sourceCode").is(f.sourceCode());
        }
        if (f.status() != null) {
            c = c.and("status").is(f.status());
        }
        if (f.dataType() != null) {
            c = c.and("dataType").is(f.dataType());
        }
        return c;
    }
}
