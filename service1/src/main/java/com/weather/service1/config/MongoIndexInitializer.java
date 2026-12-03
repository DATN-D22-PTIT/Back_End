package com.weather.service1.config;

import com.mongodb.MongoCommandException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.TimeSeriesGranularity;
import com.mongodb.client.model.TimeSeriesOptions;
import com.weather.service1.constant.MongoCollections;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Tạo collection time-series weather_grid_data và index của weather_db mà service1 dùng (idempotent), gồm cả các collection
 * dự báo lưới / biển / bão / lũ (weather_grid_forecast, marine_forecasts, tropical_cyclones, river_stations, river_discharge) và
 * thông báo (notification_events, user_notifications, notification_settings, user_devices); validator $jsonSchema của chúng chỉ do script
 * database/mongodb/02_init_weather_db.js đặt.
 * Đây là nguồn chuẩn về index của service1 ({@code spring.data.mongodb.auto-index-creation=false}, model không khai báo
 * {@code @Indexed}); tên index phải khớp với script mongosh database/mongodb/02_init_weather_db.js.
 * Thời gian giữ của các index / collection TTL lấy từ app.retention.* (đổi giá trị thì cập nhật bằng collMod khi khởi động).
 * <p>Không phải ApplicationRunner: GeoSeeder gọi ở bước "index" đầu tiên, tức là trước khi Tomcat nhận request và trước
 * lần ghi time-series đầu tiên ($geoIntersects / $near cần index 2dsphere).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MongoIndexInitializer {

    private static final String EXPIRE_AFTER_SECONDS = "expireAfterSeconds";

    private final MongoTemplate mongoTemplate;
    private final AppProperties props;

    public void ensureCollectionsAndIndexes() {
        AppProperties.RetentionProps retention = props.getRetention();
        MongoDatabase db = mongoTemplate.getDb();
        Set<String> names = db.listCollectionNames().into(new HashSet<>());
        long gridDataTtl = seconds(retention.getWeatherGridData());
        if (!names.contains(MongoCollections.WEATHER_GRID_DATA)) {
            db.createCollection(MongoCollections.WEATHER_GRID_DATA, new CreateCollectionOptions()
                    .timeSeriesOptions(new TimeSeriesOptions("observedAt").metaField("meta")
                            .granularity(TimeSeriesGranularity.MINUTES))
                    .expireAfter(gridDataTtl, TimeUnit.SECONDS));
            log.info("Đã tạo collection time-series {}", MongoCollections.WEATHER_GRID_DATA);
        } else {
            Document info = db.listCollections().filter(new Document("name", MongoCollections.WEATHER_GRID_DATA)).first();
            if (info != null && !"timeseries".equals(info.getString("type"))) {
                log.warn("{} đã tồn tại nhưng không phải time-series (type={})", MongoCollections.WEATHER_GRID_DATA, info.getString("type"));
            } else if (info != null) {
                syncCollectionTtl(db, info, gridDataTtl);
            }
        }
        ensureIndex(MongoCollections.ADMINISTRATIVE_BOUNDARIES, new Document("geometry", "2dsphere"), new IndexOptions().name("geo_boundaries_geometry"));
        ensureIndex(MongoCollections.ADMINISTRATIVE_BOUNDARIES, new Document("parentCode", 1).append("level", 1), new IndexOptions().name("ix_boundaries_parent"));
        ensureIndex(MongoCollections.ADMINISTRATIVE_BOUNDARIES, new Document("searchName", 1), new IndexOptions().name("ix_boundaries_search"));
        ensureIndex(MongoCollections.ADMINISTRATIVE_BOUNDARIES, new Document("level", 1), new IndexOptions().name("ix_boundaries_level"));
        ensureIndex(MongoCollections.GRID_POINTS, new Document("location", "2dsphere"), new IndexOptions().name("geo_grid_location"));
        ensureIndex(MongoCollections.GRID_POINTS, new Document("regionCode", 1), new IndexOptions().name("ix_grid_region"));
        ensureIndex(MongoCollections.WEATHER_GRID_DATA, new Document("meta.gridId", 1).append("observedAt", -1), new IndexOptions().name("ix_grid_data_point_time"));
        ensureIndex(MongoCollections.USER_LOCATION_CONTEXTS, new Document("location", "2dsphere"), new IndexOptions().name("geo_location_ctx"));
        ensureIndex(MongoCollections.USER_LOCATION_CONTEXTS, new Document("userId", 1).append("updatedAt", -1), new IndexOptions().name("ix_location_user"));
        ensureIndex(MongoCollections.USER_LOCATION_CONTEXTS, new Document("sessionId", 1), new IndexOptions().name("ix_location_session").sparse(true));
        ensureIndex(MongoCollections.USER_LOCATION_CONTEXTS, new Document("updatedAt", 1),
                ttl("ttl_location_ctx", retention.getUserLocationContexts()));
        ensureIndex(MongoCollections.LANDMARKS, new Document("location", "2dsphere"), new IndexOptions().name("geo_landmarks_location"));
        ensureIndex(MongoCollections.LANDMARKS, new Document("searchName", 1), new IndexOptions().name("ix_landmarks_search"));
        ensureIndex(MongoCollections.JOB_LOCKS, new Document("createdAt", 1),
                ttl("ttl_job_locks", retention.getJobLocks()));
        ensureIndex(MongoCollections.WEATHER_GRID_FORECAST, new Document("pointId", 1).append("time", 1),
                new IndexOptions().name("ux_grid_forecast_point_time").unique(true));
        ensureIndex(MongoCollections.WEATHER_GRID_FORECAST, new Document("time", 1),
                ttl("ttl_grid_forecast_time", retention.getWeatherGridForecast()));
        ensureIndex(MongoCollections.WEATHER_GRID_FORECAST, new Document("issuedAt", -1), new IndexOptions().name("ix_grid_forecast_issued"));
        ensureIndex(MongoCollections.MARINE_FORECASTS, new Document("provinceCode", 1), new IndexOptions().name("ix_marine_province"));
        ensureIndex(MongoCollections.MARINE_FORECASTS, new Document("issuedAt", 1),
                ttl("ttl_marine_issued", retention.getMarineForecasts()));
        ensureIndex(MongoCollections.TROPICAL_CYCLONES, new Document("updatedAt", 1),
                ttl("ttl_storm_updated", retention.getTropicalCyclones()));
        ensureIndex(MongoCollections.NEWS_ARTICLES, new Document("publishedAt", 1),
                ttl("ttl_news_published", props.getNews().getRetention()));
        ensureIndex(MongoCollections.RIVER_STATIONS, new Document("location", "2dsphere"), new IndexOptions().name("geo_river_station_location"));
        ensureIndex(MongoCollections.RIVER_STATIONS, new Document("provinceCode", 1), new IndexOptions().name("ix_river_station_province"));
        ensureIndex(MongoCollections.RIVER_DISCHARGE, new Document("provinceCode", 1), new IndexOptions().name("ix_river_discharge_province"));
        ensureIndex(MongoCollections.RIVER_DISCHARGE, new Document("issuedAt", 1),
                ttl("ttl_river_discharge_issued", retention.getRiverDischarge()));
        // Thông báo: chống trùng theo dedupeKey (partial: chỉ bản ghi có dedupeKey kiểu chuỗi), TTL theo expiresAt.
        ensureIndex(MongoCollections.NOTIFICATION_EVENTS, new Document("dedupeKey", 1), new IndexOptions().name("ux_events_dedupe")
                .unique(true).partialFilterExpression(new Document("dedupeKey", new Document("$type", "string"))));
        ensureIndex(MongoCollections.NOTIFICATION_EVENTS, new Document("type", 1).append("audience", 1).append("createdAt", -1),
                new IndexOptions().name("ix_events_type_time"));
        ensureIndex(MongoCollections.NOTIFICATION_EVENTS, new Document("regionCode", 1).append("createdAt", -1),
                new IndexOptions().name("ix_events_region_time"));
        ensureIndex(MongoCollections.NOTIFICATION_EVENTS, new Document("expiresAt", 1),
                new IndexOptions().name("ttl_events_expires").expireAfter(0L, TimeUnit.SECONDS));
        ensureIndex(MongoCollections.USER_NOTIFICATIONS, new Document("userId", 1).append("eventId", 1),
                new IndexOptions().name("ux_user_notification").unique(true));
        ensureIndex(MongoCollections.USER_NOTIFICATIONS, new Document("userId", 1).append("isRead", 1).append("deliveredAt", -1),
                new IndexOptions().name("ix_unread"));
        ensureIndex(MongoCollections.USER_NOTIFICATIONS, new Document("userId", 1).append("eventCreatedAt", -1),
                new IndexOptions().name("ix_user_notifications_list"));
        ensureIndex(MongoCollections.USER_NOTIFICATIONS, new Document("expiresAt", 1),
                new IndexOptions().name("ttl_user_notifications_expires").expireAfter(0L, TimeUnit.SECONDS));
        ensureIndex(MongoCollections.USER_DEVICES, new Document("token", 1), new IndexOptions().name("ux_devices_token").unique(true));
        ensureIndex(MongoCollections.USER_DEVICES, new Document("userId", 1).append("lastSeenAt", -1),
                new IndexOptions().name("ix_devices_user"));
        ensureIndex(MongoCollections.USER_DEVICES, new Document("lastSeenAt", 1),
                ttl("ttl_devices_last_seen", props.getNotification().getPush().getDeviceTtl()));
        ensureIndex(MongoCollections.NOTIFICATION_SETTINGS, new Document("userId", 1).append("notificationType", 1)
                .append("channel", 1).append("regionCode", 1), new IndexOptions().name("ux_notify_setting").unique(true));
        // hourly_forecasts / daily_forecasts thuộc service2 (service2 tạo index), service1 không ghi.
        // user_preferences: chỉ index _id (truy cập theo userId), script không khai báo index nào khác.
    }

    /** Option của index TTL {@code name} với thời gian giữ {@code retention} (app.retention.*). */
    private static IndexOptions ttl(String name, Duration retention) {
        return new IndexOptions().name(name).expireAfter(seconds(retention), TimeUnit.SECONDS);
    }

    private static long seconds(Duration retention) {
        return Math.max(0, retention.toSeconds());
    }

    /** TTL của collection time-series khác cấu hình (đã đổi app.retention.*) thì cập nhật bằng collMod. */
    private void syncCollectionTtl(MongoDatabase db, Document info, long ttlSeconds) {
        Document options = info.get("options", Document.class);
        Number current = options == null ? null : options.get(EXPIRE_AFTER_SECONDS, Number.class);
        if (current == null || current.longValue() != ttlSeconds) {
            db.runCommand(new Document("collMod", info.getString("name")).append(EXPIRE_AFTER_SECONDS, ttlSeconds));
            log.info("Đã đổi TTL {}: {} -> {} giây", info.getString("name"), current, ttlSeconds);
        }
    }

    /**
     * Tạo index nếu chưa có index cùng tên; index TTL cùng tên nhưng khác thời gian giữ (đã đổi app.retention.*) thì cập nhật
     * bằng collMod; index trùng key khác tên hoặc khác option khác chỉ ghi cảnh báo.
     */
    private void ensureIndex(String collection, Document keys, IndexOptions options) {
        MongoCollection<Document> coll = mongoTemplate.getCollection(collection);
        try {
            for (Document idx : coll.listIndexes()) {
                if (options.getName().equals(idx.getString("name"))) {
                    syncIndexTtl(collection, idx, options);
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

    private void syncIndexTtl(String collection, Document existing, IndexOptions options) {
        Long wanted = options.getExpireAfter(TimeUnit.SECONDS);
        Number current = existing.get(EXPIRE_AFTER_SECONDS, Number.class);
        if (wanted == null || current == null || current.longValue() == wanted) {
            return;
        }
        mongoTemplate.getDb().runCommand(new Document("collMod", collection)
                .append("index", new Document("name", options.getName()).append(EXPIRE_AFTER_SECONDS, wanted)));
        log.info("Đã đổi TTL index {}.{}: {} -> {} giây", collection, options.getName(), current, wanted);
    }
}
