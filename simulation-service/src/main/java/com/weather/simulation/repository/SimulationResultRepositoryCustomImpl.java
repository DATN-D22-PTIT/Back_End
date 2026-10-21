package com.weather.simulation.repository;

import com.weather.simulation.model.SimulationResult;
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
public class SimulationResultRepositoryCustomImpl implements SimulationResultRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public List<Instant> findTimeline(String sessionId) {
        List<Instant> times = mongoTemplate.findDistinct(query(where("sessionId").is(sessionId)), "forecastHour",
                SimulationResult.class, Instant.class);
        return times.stream().sorted().toList();
    }

    @Override
    public long deleteBySessionIds(Collection<String> sessionIds) {
        if (sessionIds == null || sessionIds.isEmpty()) {
            return 0;
        }
        return mongoTemplate.remove(query(where("sessionId").in(sessionIds)), SimulationResult.class).getDeletedCount();
    }

    @Override
    public Stream<SimulationResult> stream(String sessionId, Collection<String> regionCodes, int limit) {
        Criteria c = where("sessionId").is(sessionId);
        if (regionCodes != null && !regionCodes.isEmpty()) {
            c = c.and("regionCode").in(regionCodes);
        }
        Query q = query(c).with(Sort.by(Sort.Order.asc("forecastHour"), Sort.Order.asc("regionCode"))).limit(limit);
        return mongoTemplate.stream(q, SimulationResult.class);
    }
}
