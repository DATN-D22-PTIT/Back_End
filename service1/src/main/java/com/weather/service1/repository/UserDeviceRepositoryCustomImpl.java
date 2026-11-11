package com.weather.service1.repository;

import com.weather.service1.model.DevicePlatform;
import com.weather.service1.model.UserDevice;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class UserDeviceRepositoryCustomImpl implements UserDeviceRepositoryCustom {

    private static final String TOKEN = "token";
    private static final String USER_ID = "userId";
    private static final String LAST_SEEN_AT = "lastSeenAt";

    private final MongoTemplate mongoTemplate;

    @Override
    public UserDevice register(String token, String userId, DevicePlatform platform, String locale, String appVersion,
                               Instant now) {
        Update update = new Update()
                .set(USER_ID, userId)
                .set("platform", platform)
                .set("locale", locale)
                .set("appVersion", appVersion)
                .set(LAST_SEEN_AT, now)
                .setOnInsert("createdAt", now);
        return mongoTemplate.findAndModify(query(where(TOKEN).is(token)), update,
                FindAndModifyOptions.options().upsert(true).returnNew(true), UserDevice.class);
    }

    @Override
    public long trimToLatest(String userId, int keep) {
        Query older = query(where(USER_ID).is(userId)).with(Sort.by(Sort.Direction.DESC, LAST_SEEN_AT)).skip(Math.max(0, keep));
        older.fields().include("_id");
        List<String> ids = mongoTemplate.find(older, UserDevice.class).stream().map(UserDevice::getId).toList();
        if (ids.isEmpty()) {
            return 0;
        }
        return mongoTemplate.remove(query(where("_id").in(ids)), UserDevice.class).getDeletedCount();
    }

    @Override
    public boolean delete(String userId, String token) {
        return mongoTemplate.remove(query(where(TOKEN).is(token).and(USER_ID).is(userId)), UserDevice.class)
                .getDeletedCount() > 0;
    }

    @Override
    public List<UserDevice> findByUserIds(Collection<String> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return List.of();
        }
        return mongoTemplate.find(query(where(USER_ID).in(userIds)), UserDevice.class);
    }

    @Override
    public long deleteTokens(Collection<String> tokens) {
        if (tokens == null || tokens.isEmpty()) {
            return 0;
        }
        return mongoTemplate.remove(query(where(TOKEN).in(tokens)), UserDevice.class).getDeletedCount();
    }
}
