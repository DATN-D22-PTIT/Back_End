package com.weather.simulation.repository;

import com.weather.simulation.constant.SimulationStatuses;
import com.weather.simulation.model.ObservedWeatherHistory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.stream.Stream;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class ObservedWeatherHistoryRepositoryCustomImpl implements ObservedWeatherHistoryRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public List<ObservedWeatherHistory> findHourly(Collection<String> regionCodes, Instant from, Instant to) {
        Query q = query(filter(regionCodes, SimulationStatuses.GRANULARITY_HOURLY, from, to))
                .with(Sort.by(Sort.Order.asc("meta.regionCode"), Sort.Order.asc("observedAt")));
        return mongoTemplate.find(q, ObservedWeatherHistory.class);
    }

    @Override
    public List<ObservedWeatherHistory> findPage(Collection<String> regionCodes, String granularity, Instant from, Instant to,
                                                 boolean ascending, long offset, int limit) {
        Sort.Direction dir = ascending ? Sort.Direction.ASC : Sort.Direction.DESC;
        Query q = query(filter(regionCodes, granularity, from, to))
                .with(Sort.by(new Sort.Order(dir, "observedAt"), Sort.Order.asc("meta.regionCode")))
                .skip(offset)
                .limit(limit);
        return mongoTemplate.find(q, ObservedWeatherHistory.class);
    }

    @Override
    public long count(Collection<String> regionCodes, String granularity, Instant from, Instant to) {
        return mongoTemplate.count(query(filter(regionCodes, granularity, from, to)), ObservedWeatherHistory.class);
    }

    @Override
    public Stream<ObservedWeatherHistory> stream(Collection<String> regionCodes, String granularity, Instant from, Instant to,
                                                 int limit) {
        Query q = query(filter(regionCodes, granularity, from, to))
                .with(Sort.by(Sort.Order.asc("observedAt"), Sort.Order.asc("meta.regionCode")))
                .limit(limit);
        return mongoTemplate.stream(q, ObservedWeatherHistory.class);
    }

    private static Criteria filter(Collection<String> regionCodes, String granularity, Instant from, Instant to) {
        Criteria c = where("meta.granularity").is(granularity).and("observedAt").gte(from).lt(to);
        if (regionCodes != null && !regionCodes.isEmpty()) {
            c = c.and("meta.regionCode").in(regionCodes);
        }
        return c;
    }
}
