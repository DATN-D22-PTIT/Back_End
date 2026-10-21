package com.weather.service2.repository;

import com.weather.service2.constant.ForecastSources;
import com.weather.service2.model.ObservedWeatherHistory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class ObservedWeatherHistoryRepositoryCustomImpl implements ObservedWeatherHistoryRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public boolean existsAt(String regionCode, Instant observedAt) {
        Query q = query(where("meta.regionCode").is(regionCode)
                .and("meta.granularity").is(ForecastSources.GRANULARITY_HOURLY)
                .and("observedAt").is(observedAt));
        return mongoTemplate.exists(q, ObservedWeatherHistory.class);
    }

    @Override
    public void insertAll(List<ObservedWeatherHistory> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        mongoTemplate.insert(records, ObservedWeatherHistory.class);
    }

    @Override
    public int replaceHourly(String regionCode, List<ObservedWeatherHistory> records) {
        if (records == null || records.isEmpty()) {
            return 0;
        }
        List<Instant> times = records.stream().map(ObservedWeatherHistory::getObservedAt).distinct().toList();
        Query existing = query(where("meta.regionCode").is(regionCode)
                .and("meta.granularity").is(ForecastSources.GRANULARITY_HOURLY)
                .and("observedAt").in(times));
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.ORDERED, ObservedWeatherHistory.class);
        ops.remove(existing);
        ops.insert(records);
        return ops.execute().getInsertedCount();
    }

    @Override
    public Optional<Instant> findLatestHourlyTime(String regionCode) {
        Query q = query(where("meta.regionCode").is(regionCode)
                .and("meta.granularity").is(ForecastSources.GRANULARITY_HOURLY))
                .with(Sort.by(Sort.Direction.DESC, "observedAt"))
                .limit(1);
        q.fields().include("observedAt");
        return Optional.ofNullable(mongoTemplate.findOne(q, ObservedWeatherHistory.class))
                .map(ObservedWeatherHistory::getObservedAt);
    }

    @Override
    public List<ObservedWeatherHistory> findHourly(String regionCode, Instant from, Instant to) {
        Query q = query(where("meta.regionCode").is(regionCode)
                .and("meta.granularity").is(ForecastSources.GRANULARITY_HOURLY)
                .and("observedAt").gte(from).lt(to))
                .with(Sort.by(Sort.Direction.ASC, "observedAt"));
        return mongoTemplate.find(q, ObservedWeatherHistory.class);
    }
}
