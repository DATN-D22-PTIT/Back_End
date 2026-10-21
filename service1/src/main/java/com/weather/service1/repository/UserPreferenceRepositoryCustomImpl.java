package com.weather.service1.repository;

import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.NotificationPreference;
import com.weather.service1.model.UserPreference;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class UserPreferenceRepositoryCustomImpl implements UserPreferenceRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public UserPreference setWatchedRegionCodes(String userId, List<String> regionCodes, Instant updatedAt) {
        return setField(userId, "watchedRegionCodes", regionCodes, updatedAt);
    }

    @Override
    public UserPreference setCommuteWindows(String userId, List<CommuteWindow> windows, Instant updatedAt) {
        return setField(userId, "commuteWindows", windows, updatedAt);
    }

    @Override
    public UserPreference setNotifications(String userId, NotificationPreference notifications, String defaultRegionCode,
                                           Instant updatedAt) {
        return update(userId, new Update().set("notifications", notifications).set("defaultRegionCode", defaultRegionCode)
                .set("updatedAt", updatedAt));
    }

    @Override
    public UserPreference setPersonal(String userId, Map<String, String> fields, Instant updatedAt) {
        Update update = new Update().set("updatedAt", updatedAt);
        fields.forEach(update::set);
        Query q = query(where("_id").is(userId));
        q.fields().include("defaultRegionCode", "tempUnit", "windUnit", "language", "themeMode", "updatedAt");
        return mongoTemplate.findAndModify(q, update, FindAndModifyOptions.options().upsert(true).returnNew(true),
                UserPreference.class);
    }

    private UserPreference setField(String userId, String field, Object value, Instant updatedAt) {
        return update(userId, new Update().set(field, value).set("updatedAt", updatedAt));
    }

    private UserPreference update(String userId, Update update) {
        // _id là @MongoId(FieldType.STRING): userId dạng hex 24 ký tự vẫn được giữ là chuỗi khi lọc / upsert.
        Query q = query(where("_id").is(userId));
        q.fields().include("watchedRegionCodes", "commuteWindows", "notifications", "defaultRegionCode", "updatedAt");
        return mongoTemplate.findAndModify(q, update, FindAndModifyOptions.options().upsert(true).returnNew(true),
                UserPreference.class);
    }
}
