package com.weather.service1.repository;

import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.UserPreference;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.List;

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

    private UserPreference setField(String userId, String field, Object value, Instant updatedAt) {
        // _id là @MongoId(FieldType.STRING): userId dạng hex 24 ký tự vẫn được giữ là chuỗi khi lọc / upsert.
        Query q = query(where("_id").is(userId));
        q.fields().include("watchedRegionCodes", "commuteWindows", "updatedAt");
        return mongoTemplate.findAndModify(q, new Update().set(field, value).set("updatedAt", updatedAt),
                FindAndModifyOptions.options().upsert(true).returnNew(true), UserPreference.class);
    }
}
