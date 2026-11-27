package com.weather.simulation.repository;

import com.weather.simulation.constant.MetricKeys;
import com.weather.simulation.model.HourlyForecast;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class HourlyForecastRepositoryCustomImpl implements HourlyForecastRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public List<HourlyForecast> findRange(Collection<String> regionCodes, Instant from, Instant to,
                                          String sourceType, String sourceCode) {
        Query q = query(where("regionCode").in(regionCodes)
                .and("forecastTime").gte(from).lt(to)
                .and("sourceType").is(sourceType)
                .and("sourceCode").is(sourceCode))
                .with(Sort.by(Sort.Order.asc("regionCode"), Sort.Order.asc("forecastTime"), Sort.Order.desc("issuedAt")));
        q.fields().include("regionCode").include("forecastTime").include("issuedAt");
        MetricKeys.ALL.forEach(k -> q.fields().include("metrics." + k));
        q.fields().include("metrics." + MetricKeys.WIND_DIRECTION);
        return mongoTemplate.find(q, HourlyForecast.class);
    }
}
