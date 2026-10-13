package com.weather.service1.repository;

import com.weather.service1.model.NotificationEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.util.Collection;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class NotificationEventRepositoryCustomImpl implements NotificationEventRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public List<NotificationEvent> upsertByDedupeKey(Collection<NotificationEvent> events) {
        if (events.isEmpty()) {
            return List.of();
        }
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, NotificationEvent.class);
        for (NotificationEvent e : events) {
            Update update = new Update()
                    .setOnInsert("type", e.getType())
                    .setOnInsert("severity", e.getSeverity())
                    .setOnInsert("title", e.getTitle())
                    .setOnInsert("content", e.getContent())
                    .setOnInsert("messageKey", e.getMessageKey())
                    .setOnInsert("params", e.getParams())
                    .setOnInsert("regionCode", e.getRegionCode())
                    .setOnInsert("audience", e.getAudience())
                    .setOnInsert("link", e.getLink())
                    .setOnInsert("createdBy", e.getCreatedBy())
                    .setOnInsert("createdAt", e.getCreatedAt())
                    .max("expiresAt", e.getExpiresAt());
            ops.upsert(query(where("dedupeKey").is(e.getDedupeKey())), update);
        }
        ops.execute();
        Query q = query(where("dedupeKey").in(events.stream().map(NotificationEvent::getDedupeKey).toList()));
        q.fields().include("type", "dedupeKey", "createdAt", "expiresAt");
        return mongoTemplate.find(q, NotificationEvent.class);
    }
}
