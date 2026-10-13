package com.weather.service1.repository;

import com.weather.service1.model.NotificationChannel;
import com.weather.service1.model.NotificationSetting;
import com.weather.service1.model.NotificationType;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.BulkOperations;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Map;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class NotificationSettingRepositoryCustomImpl implements NotificationSettingRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void upsertGeneral(String userId, NotificationChannel channel, Map<NotificationType, Boolean> enabledByType,
                              Instant updatedAt) {
        if (enabledByType.isEmpty()) {
            return;
        }
        BulkOperations ops = mongoTemplate.bulkOps(BulkOperations.BulkMode.UNORDERED, NotificationSetting.class);
        enabledByType.forEach((type, enabled) -> ops.upsert(
                // regionCode: null khớp cả bản ghi thiếu trường; khi thêm mới MongoDB chép điều kiện bằng vào bản ghi (regionCode
                // = null, khóa của ux_notify_setting).
                query(where("userId").is(userId).and("notificationType").is(type).and("channel").is(channel)
                        .and("regionCode").is(null)),
                new Update().set("enabled", enabled).set("updatedAt", updatedAt)));
        ops.execute();
    }
}
