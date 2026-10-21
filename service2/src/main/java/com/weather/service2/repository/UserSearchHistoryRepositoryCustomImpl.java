package com.weather.service2.repository;

import com.weather.service2.model.UserSearchHistory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class UserSearchHistoryRepositoryCustomImpl implements UserSearchHistoryRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void upsertRecent(String userId, String regionCode, String query, String placeName,
                             GeoJsonPoint location, Instant searchedAt) {
        Query key = query(where("userId").is(userId).and("regionCode").is(regionCode));
        Update update = new Update()
                .set("placeName", placeName)
                .set("location", location)
                .set("searchedAt", searchedAt);
        if (query != null) {
            update.set("query", query);
        } else {
            update.setOnInsert("query", placeName);
        }
        mongoTemplate.upsert(key, update, UserSearchHistory.class);
    }

    @Override
    public List<UserSearchHistory> findRecent(String userId, int limit) {
        Query q = query(where("userId").is(userId))
                .with(Sort.by(Sort.Direction.DESC, "searchedAt"))
                .limit(Math.max(1, limit));
        return mongoTemplate.find(q, UserSearchHistory.class);
    }

    @Override
    public boolean deleteRecent(String userId, String regionCode) {
        Query q = query(where("userId").is(userId).and("regionCode").is(regionCode));
        return mongoTemplate.remove(q, UserSearchHistory.class).getDeletedCount() > 0;
    }

    @Override
    public void trim(String userId, int max) {
        Query q = query(where("userId").is(userId))
                .with(Sort.by(Sort.Direction.DESC, "searchedAt"));
        q.fields().include("_id");
        List<UserSearchHistory> all = mongoTemplate.find(q, UserSearchHistory.class);
        if (all.size() <= max) {
            return;
        }
        List<Object> oldIds = all.subList(max, all.size()).stream().map(UserSearchHistory::getId).map(id -> (Object) id).toList();
        mongoTemplate.remove(query(where("_id").in(oldIds)), UserSearchHistory.class);
    }
}
