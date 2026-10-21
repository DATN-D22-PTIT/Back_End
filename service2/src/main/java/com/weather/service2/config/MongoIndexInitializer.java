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

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Tạo collection time-series observed_weather_history và index của weather_db mà service2 dùng (idempotent).
 * Đây là nguồn chuẩn về index của service2 ({@code auto-index-creation=false}); tên index phải khớp script
 * database/mongodb/02_init_weather_db.js. Chạy khi ứng dụng sẵn sàng (trước các request sau đó). TTL lấy từ cấu hình
 * (app.mongo.*, app.forecast.archive.retention).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MongoIndexInitializer implements SmartInitializingSingleton {

    /** TTL tùy chọn của forecast_archive (chỉ có khi cấu hình app.forecast.archive.retention). */
    public static final String ARCHIVE_TTL_INDEX = "ttl_archive_created";

    private final MongoTemplate mongoTemplate;
    private final AppProperties props;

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

        // Lưu trữ chuỗi dự báo tỉnh (huấn luyện AI): một document mỗi (tỉnh, lượt phát hành); TTL chỉ khi cấu hình retention.
        ensureIndex(MongoCollections.FORECAST_ARCHIVE,
                new Document("regionCode", 1).append("issuedAt", 1),
                new IndexOptions().name("ux_archive_region_issue").unique(true));
        ensureIndex(MongoCollections.FORECAST_ARCHIVE,
                new Document("regionCode", 1).append("startTime", 1),
                new IndexOptions().name("ix_archive_region_start"));
        Duration retention = props.getForecast().getArchive().getRetention();
        if (retention != null && retention.toSeconds() > 0) {
            ensureTtlIndex(MongoCollections.FORECAST_ARCHIVE, "createdAt", ARCHIVE_TTL_INDEX, retention, true);
        } else {
            dropIndexIfExists(MongoCollections.FORECAST_ARCHIVE, ARCHIVE_TTL_INDEX);
        }

        // Quan trắc lịch sử (time-series).
        ensureIndex(MongoCollections.OBSERVED_WEATHER_HISTORY,
                new Document("meta.regionCode", 1).append("meta.granularity", 1).append("observedAt", -1),
                new IndexOptions().name("ix_history_region_time"));

        // Lịch sử tìm kiếm theo user (collection của service2: đổi TTL trong cấu hình thì chỉnh index bằng collMod).
        ensureIndex(MongoCollections.USER_SEARCH_HISTORIES,
                new Document("userId", 1).append("searchedAt", -1),
                new IndexOptions().name("ix_search_user"));
        ensureTtlIndex(MongoCollections.USER_SEARCH_HISTORIES, "searchedAt", "ttl_search",
                props.getMongo().getSearchHistoryTtl(), true);

        // Khóa job (dùng chung với service1): chỉ tạo khi chưa có, không chỉnh TTL của service khác.
        ensureTtlIndex(MongoCollections.JOB_LOCKS, "createdAt", "ttl_job_locks", props.getMongo().getJobLockTtl(), false);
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

    /**
     * Index TTL {@code name} trên {@code field}: chưa có thì tạo; đã có mà khác thời gian thì chỉnh bằng collMod (khi
     * {@code adjustExisting}) hoặc chỉ cảnh báo.
     */
    private void ensureTtlIndex(String collection, String field, String name, Duration ttl, boolean adjustExisting) {
        if (ttl == null || ttl.toSeconds() <= 0) {
            log.warn("TTL {}.{} không hợp lệ ({}), bỏ qua", collection, name, ttl);
            return;
        }
        long seconds = ttl.toSeconds();
        MongoCollection<Document> coll = mongoTemplate.getCollection(collection);
        for (Document idx : coll.listIndexes()) {
            if (!name.equals(idx.getString("name"))) {
                continue;
            }
            Number current = idx.get("expireAfterSeconds", Number.class);
            if (current != null && current.longValue() == seconds) {
                return;
            }
            if (adjustExisting) {
                mongoTemplate.getDb().runCommand(new Document("collMod", collection)
                        .append("index", new Document("name", name).append("expireAfterSeconds", seconds)));
                log.info("Đã đổi TTL {}.{} thành {} giây", collection, name, seconds);
            } else {
                log.warn("Index {}.{} có TTL {} giây khác cấu hình {} giây, giữ nguyên", collection, name, current, seconds);
            }
            return;
        }
        ensureIndex(collection, new Document(field, 1),
                new IndexOptions().name(name).expireAfter(seconds, TimeUnit.SECONDS));
    }

    private void dropIndexIfExists(String collection, String name) {
        MongoCollection<Document> coll = mongoTemplate.getCollection(collection);
        for (Document idx : coll.listIndexes()) {
            if (name.equals(idx.getString("name"))) {
                coll.dropIndex(name);
                log.info("Đã xóa index {}.{} (không còn cấu hình thời gian giữ)", collection, name);
                return;
            }
        }
    }
}
