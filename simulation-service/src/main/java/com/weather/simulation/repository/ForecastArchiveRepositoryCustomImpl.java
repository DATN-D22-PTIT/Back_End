package com.weather.simulation.repository;

import com.weather.simulation.constant.MetricKeys;
import com.weather.simulation.model.ForecastArchive;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class ForecastArchiveRepositoryCustomImpl implements ForecastArchiveRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public List<ForecastArchive> findCandidates(Collection<String> regionCodes, Instant from, Instant to, int maxLeadHours) {
        Query q = query(where("regionCode").in(regionCodes)
                .and("startTime").gte(from.minus(Duration.ofHours(Math.max(1, maxLeadHours)))).lt(to))
                .with(Sort.by(Sort.Order.desc("issuedAt")));
        q.fields().include("regionCode").include("issuedAt").include("startTime").include("stepHours").include("leadHours");
        MetricKeys.ALL.forEach(k -> q.fields().include("series." + k));
        q.fields().include("series." + MetricKeys.WIND_DIRECTION);
        return mongoTemplate.find(q, ForecastArchive.class);
    }
}
