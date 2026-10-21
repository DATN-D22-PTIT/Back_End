package com.weather.service2.repository;

import com.weather.service2.constant.Ingestions;
import com.weather.service2.model.WeatherDataSource;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;

import java.time.Instant;
import java.util.Optional;

import static org.springframework.data.mongodb.core.query.Criteria.where;
import static org.springframework.data.mongodb.core.query.Query.query;

@RequiredArgsConstructor
public class WeatherDataSourceRepositoryCustomImpl implements WeatherDataSourceRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    @Override
    public void updateSyncStatus(WeatherDataSource onInsert, String status, boolean synced, Instant now) {
        // Bước 1: nguồn đã có và không bị tắt -> cập nhật trạng thái (điều kiện status != INACTIVE nằm trong filter).
        Update active = new Update().set("status", status).set("updatedAt", now);
        if (synced) {
            active.set("lastSyncAt", now);
        }
        Query notInactive = query(where("_id").is(onInsert.getId()).and("status").ne(Ingestions.SOURCE_INACTIVE));
        if (mongoTemplate.updateFirst(notInactive, active, WeatherDataSource.class).getMatchedCount() > 0) {
            return;
        }
        // Bước 2: chưa có bản ghi -> tạo mới; đang INACTIVE -> giữ nguyên trạng thái, chỉ ghi lastSyncAt khi đồng bộ được.
        Update upsert = new Update()
                .setOnInsert("name", onInsert.getName())
                .setOnInsert("type", onInsert.getType())
                .setOnInsert("connectionMethod", onInsert.getConnectionMethod())
                .setOnInsert("endpointUrl", onInsert.getEndpointUrl())
                .setOnInsert("coverageArea", onInsert.getCoverageArea())
                .setOnInsert("createdAt", onInsert.getCreatedAt() == null ? now : onInsert.getCreatedAt())
                .setOnInsert("status", status)
                .setOnInsert("updatedAt", now);
        if (synced) {
            upsert.set("lastSyncAt", now);
        } else {
            upsert.setOnInsert("lastSyncAt", null);
        }
        mongoTemplate.upsert(query(where("_id").is(onInsert.getId())), upsert, WeatherDataSource.class);
    }

    @Override
    public Optional<String> findStatus(String id) {
        Query q = query(where("_id").is(id));
        q.fields().include("status");
        WeatherDataSource one = mongoTemplate.findOne(q, WeatherDataSource.class);
        return one == null ? Optional.empty() : Optional.ofNullable(one.getStatus());
    }
}
