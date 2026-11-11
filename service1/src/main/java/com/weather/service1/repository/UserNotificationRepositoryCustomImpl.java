package com.weather.service1.repository;

import com.weather.service1.model.NotificationType;
import com.weather.service1.model.UserNotification;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class UserNotificationRepositoryCustomImpl implements UserNotificationRepositoryCustom {

    private static final String USER_ID = "userId";
    private static final String EVENT_ID = "eventId";
    private static final String IS_READ = "isRead";
    private static final String DELETED = "deleted";

    private final MongoTemplate mongoTemplate;

    @Override
    public List<UserNotification> upsertAll(Collection<UserNotification> notifications) {
        List<UserNotification> valid = notifications.stream().filter(n -> ObjectId.isValid(n.getEventId())).toList();
        if (valid.isEmpty()) {
            return List.of();
        }
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, UserNotification.class);
        for (UserNotification n : valid) {
            Update update = new Update()
                    .setOnInsert("channel", n.getChannel())
                    .setOnInsert("type", n.getType())
                    .setOnInsert(IS_READ, false)
                    .setOnInsert(DELETED, false)
                    .setOnInsert("deliveredAt", n.getDeliveredAt())
                    .setOnInsert("readAt", null)
                    .setOnInsert("eventCreatedAt", n.getEventCreatedAt())
                    .max("expiresAt", n.getExpiresAt());
            ops.upsert(query(where(USER_ID).is(n.getUserId()).and(EVENT_ID).is(new ObjectId(n.getEventId()))), update);
        }
        // getIndex() của mỗi upsert = vị trí trong danh sách thao tác = vị trí trong valid.
        return ops.execute().getUpserts().stream().map(u -> valid.get(u.getIndex())).toList();
    }

    @Override
    public List<UserNotification> findPage(String userId, boolean unreadOnly, NotificationType type, long skip, int limit) {
        Query q = query(filter(userId, unreadOnly, type))
                .with(Sort.by(Sort.Order.desc("eventCreatedAt"), Sort.Order.desc("_id")))
                .skip(skip)
                .limit(limit);
        return mongoTemplate.find(q, UserNotification.class);
    }

    @Override
    public long count(String userId, boolean unreadOnly, NotificationType type) {
        return mongoTemplate.count(query(filter(userId, unreadOnly, type)), UserNotification.class);
    }

    @Override
    public Optional<UserNotification> findActive(String userId, String eventId) {
        if (!ObjectId.isValid(eventId)) {
            return Optional.empty();
        }
        return Optional.ofNullable(mongoTemplate.findOne(query(active(userId, eventId)), UserNotification.class));
    }

    @Override
    public Optional<UserNotification> markRead(String userId, String eventId, Instant readAt) {
        if (!ObjectId.isValid(eventId)) {
            return Optional.empty();
        }
        // Chỉ ghi readAt ở lần đọc đầu; đã đọc thì trả nguyên bản ghi.
        UserNotification updated = mongoTemplate.findAndModify(query(active(userId, eventId).and(IS_READ).is(false)),
                new Update().set(IS_READ, true).set("readAt", readAt), FindAndModifyOptions.options().returnNew(true),
                UserNotification.class);
        return updated != null ? Optional.of(updated) : findActive(userId, eventId);
    }

    @Override
    public long markAllRead(String userId, Instant readAt) {
        return mongoTemplate.updateMulti(query(filter(userId, true, null)), new Update().set(IS_READ, true).set("readAt", readAt),
                UserNotification.class).getModifiedCount();
    }

    @Override
    public boolean softDelete(String userId, String eventId) {
        if (!ObjectId.isValid(eventId)) {
            return false;
        }
        return mongoTemplate.updateFirst(query(active(userId, eventId)), new Update().set(DELETED, true), UserNotification.class)
                .getMatchedCount() > 0;
    }

    @Override
    public Set<String> findExistingEventIds(String userId, Collection<String> eventIds) {
        List<ObjectId> ids = eventIds.stream().filter(ObjectId::isValid).map(ObjectId::new).toList();
        if (ids.isEmpty()) {
            return Set.of();
        }
        Query q = query(where(USER_ID).is(userId).and(EVENT_ID).in(ids));
        q.fields().include(EVENT_ID);
        Set<String> out = new HashSet<>();
        mongoTemplate.find(q, UserNotification.class).stream().map(UserNotification::getEventId).filter(Objects::nonNull)
                .forEach(out::add);
        return out;
    }

    /** Thông báo chưa xóa của người dùng (bản ghi cũ không có trường deleted cũng tính là chưa xóa). */
    private static Criteria filter(String userId, boolean unreadOnly, NotificationType type) {
        Criteria c = where(USER_ID).is(userId).and(DELETED).ne(true);
        if (unreadOnly) {
            c = c.and(IS_READ).is(false);
        }
        if (type != null) {
            c = c.and("type").is(type);
        }
        return c;
    }

    private static Criteria active(String userId, String eventId) {
        return where(USER_ID).is(userId).and(EVENT_ID).is(new ObjectId(eventId)).and(DELETED).ne(true);
    }
}
