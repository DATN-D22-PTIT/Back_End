package com.weather.service2.config;

import com.mongodb.MongoCommandException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.TimeSeriesGranularity;
import com.mongodb.client.model.TimeSeriesOptions;
import com.weather.service2.constant.MongoCollections;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Tạo collection time-series observed_weather_history và index của weather_db mà service2 dùng (idempotent).
 * Đây là nguồn chuẩn về index của service2 ({@code auto-index-creation=false}); tên index phải khớp script
 * database/mongodb/02_init_weather_db.js. Chạy khi ứng dụng sẵn sàng (trước các request sau đó).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MongoIndexInitializer implements SmartInitializingSingleton {

    /** TTL user_search_histories (180 ngày). */
    private static final long SEARCH_HISTORY_TTL_SECONDS = 15_552_000L;
    /** TTL job_locks (2 ngày). */
    private static final long JOB_LOCK_TTL_SECONDS = 172_800L;

    private final MongoTemplate mongoTemplate;

    @Override
    public void afterSingletonsInstantiated() {
        ensureCollectionsAndIndexes();
    }

    public void ensureCollectionsAndIndexes() {
        MongoDatabase db = mongoTemplate.getDb();
        Set<String> names = db.listCollectionNames().into(new HashSet<>());
        if (!names.contains(MongoCollections.OBSERVED_WEATHER_HISTORY)) {
            db.createCollection(MongoCollections.OBSERVED_WEATHER_HISTORY, new CreateCollectionOptions()
                    .timeSeriesOptions(new TimeSeriesOptions("observedAt").metaField("meta")
                            .granularity(TimeSeriesGranularity.HOURS)));
            log.info("Đã tạo collection time-series {}", MongoCollections.OBSERVED_WEATHER_HISTORY);
        } else {
            Document info = db.listCollections().filter(new Document("name", MongoCollections.OBSERVED_WEATHER_HISTORY)).first();
            if (info != null && !"timeseries".equals(info.getString("type"))) {
                log.warn("{} đã tồn tại nhưng không phải time-series (type={})",
                        MongoCollections.OBSERVED_WEATHER_HISTORY, info.getString("type"));
            }
        }

        // Ranh giới hành chính: cần 2dsphere cho resolve ($geoIntersects / $near).
        ensureIndex(MongoCollections.ADMINISTRATIVE_BOUNDARIES, new Document("geometry", "2dsphere"),
                new IndexOptions().name("geo_boundaries_geometry"));
        ensureIndex(MongoCollections.ADMINISTRATIVE_BOUNDARIES, new Document("parentCode", 1).append("level", 1),
                new IndexOptions().name("ix_boundaries_parent"));
        ensureIndex(MongoCollections.ADMINISTRATIVE_BOUNDARIES, new Document("searchName", 1),
                new IndexOptions().name("ix_boundaries_search"));
        ensureIndex(MongoCollections.ADMINISTRATIVE_BOUNDARIES, new Document("level", 1),
                new IndexOptions().name("ix_boundaries_level"));

        // Dự báo giờ / ngày: unique theo (regionCode, thời điểm, issuedAt, nguồn) để upsert.
        ensureIndex(MongoCollections.HOURLY_FORECASTS,
                new Document("regionCode", 1).append("forecastTime", 1).append("issuedAt", 1)
                        .append("sourceType", 1).append("sourceCode", 1).append("modelVersionId", 1),
                new IndexOptions().name("ux_hourly_forecast").unique(true));
        ensureIndex(MongoCollections.HOURLY_FORECASTS,
                new Document("regionCode", 1).append("forecastTime", 1).append("issuedAt", -1),
                new IndexOptions().name("ix_hourly_latest"));
        ensureIndex(MongoCollections.DAILY_FORECASTS,
                new Document("regionCode", 1).append("forecastDate", 1).append("issuedAt", 1)
                        .append("sourceType", 1).append("sourceCode", 1).append("modelVersionId", 1),
                new IndexOptions().name("ux_daily_forecast").unique(true));
        ensureIndex(MongoCollections.DAILY_FORECASTS,
                new Document("regionCode", 1).append("forecastDate", 1).append("issuedAt", -1),
                new IndexOptions().name("ix_daily_latest"));

        // Quan trắc lịch sử (time-series).
        ensureIndex(MongoCollections.OBSERVED_WEATHER_HISTORY,
                new Document("meta.regionCode", 1).append("meta.granularity", 1).append("observedAt", -1),
                new IndexOptions().name("ix_history_region_time"));

        // Lịch sử tìm kiếm theo user.
        ensureIndex(MongoCollections.USER_SEARCH_HISTORIES,
                new Document("userId", 1).append("searchedAt", -1),
                new IndexOptions().name("ix_search_user"));
        ensureIndex(MongoCollections.USER_SEARCH_HISTORIES, new Document("searchedAt", 1),
                new IndexOptions().name("ttl_search").expireAfter(SEARCH_HISTORY_TTL_SECONDS, TimeUnit.SECONDS));

        // Khóa job quan trắc.
        ensureIndex(MongoCollections.JOB_LOCKS, new Document("createdAt", 1),
                new IndexOptions().name("ttl_job_locks").expireAfter(JOB_LOCK_TTL_SECONDS, TimeUnit.SECONDS));
    }

    /** Tạo index nếu chưa có index cùng tên; index trùng key khác tên hoặc khác option chỉ ghi cảnh báo. */
    private void ensureIndex(String collection, Document keys, IndexOptions options) {
        MongoCollection<Document> coll = mongoTemplate.getCollection(collection);
        try {
            for (Document idx : coll.listIndexes()) {
                if (options.getName().equals(idx.getString("name"))) {
                    return;
                }
            }
            coll.createIndex(keys, options);
            log.info("Đã tạo index {}.{}", collection, options.getName());
        } catch (MongoCommandException e) {
            if (e.getErrorCode() == 85 || e.getErrorCode() == 86) {
                log.warn("Index {}.{} trùng định nghĩa đã có, giữ nguyên: {}", collection, options.getName(), e.getErrorMessage());
            } else {
                throw e;
            }
        }
    }
}
