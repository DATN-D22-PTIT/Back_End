package com.weather.service1.boundary;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.MongoBulkWriteException;
import com.mongodb.MongoCommandException;
import com.mongodb.bulk.BulkWriteError;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.BulkWriteOptions;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.IndexOptions;
import com.mongodb.client.model.ReplaceOneModel;
import com.mongodb.client.model.ReplaceOptions;
import com.mongodb.client.model.TimeSeriesGranularity;
import com.mongodb.client.model.TimeSeriesOptions;
import com.mongodb.client.model.UpdateOneModel;
import com.mongodb.client.model.UpdateOptions;
import com.mongodb.client.model.WriteModel;
import com.weather.service1.basemap.LayerConfigService;
import com.weather.service1.common.GeoJsonGeometries;
import com.weather.service1.common.TextNormalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Seed dữ liệu địa lý khi khởi động (idempotent, không bao giờ làm hỏng startup):
 * index theo hợp đồng chung, collection time-series weather_grid_data, ranh giới 34 tỉnh + 3.321 xã (PIP),
 * địa danh, cấu hình lớp bản đồ mặc định, nguồn OPEN_METEO.
 * <p>Chạy trong {@link SmartInitializingSingleton} (trước khi Tomcat nhận request) để reverse / search không bao giờ
 * thấy administrative_boundaries rỗng rồi cache kết quả "ngoài Việt Nam".
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GeoSeeder implements SmartInitializingSingleton {

    public static final String BOUNDARIES = "administrative_boundaries";
    public static final String LANDMARKS = "landmarks";
    public static final String GRID_POINTS = "grid_points";
    public static final String GRID_DATA = "weather_grid_data";
    public static final String LOCATION_CONTEXTS = "user_location_contexts";
    public static final String LAYER_CONFIGS = "weather_layer_configs";
    public static final String DATA_SOURCES = "weather_data_sources";
    public static final String JOB_LOCKS = "job_locks";

    private static final Date EFFECTIVE_FROM = Date.from(Instant.parse("2025-07-01T00:00:00Z"));
    private static final String SOURCE_PROVINCE = "service1/geo/pip/provinces-pip (thanglequoc v5.2.0) + NamLee1810";
    private static final String SOURCE_COMMUNE = "service1/geo/pip/communes-pip (thanglequoc v5.2.0)";
    private static final int BATCH = 200;
    private static final String PROVINCES_PIP = "geo/pip/provinces-pip.geojson.gz";
    private static final String COMMUNES_PIP = "geo/pip/communes-pip.geojson.gz";

    private final MongoTemplate mongo;
    private final ObjectMapper mapper;
    private final UnitCatalog catalog;
    private volatile boolean ready;

    /** true khi seed đã chạy xong (kể cả khi một bước lỗi). */
    public boolean isReady() {
        return ready;
    }

    @Override
    public void afterSingletonsInstantiated() {
        try {
            seed();
        } finally {
            ready = true;
        }
    }

    void seed() {
        long start = System.currentTimeMillis();
        step("index", this::ensureCollectionsAndIndexes);
        step("tỉnh", this::upsertProvinces);
        step("xã", this::upsertCommunes);
        step("địa danh", this::seedLandmarks);
        step("lớp bản đồ", this::seedLayerConfigs);
        step("nguồn dữ liệu", this::seedDataSource);
        step("đồng bộ tên tỉnh", this::syncProvinceNames);
        try {
            MongoCollection<Document> b = mongo.getCollection(BOUNDARIES);
            log.info("Seed địa lý xong sau {} ms: administrative_boundaries tỉnh={}, xã={}; landmarks={}; weather_layer_configs={}",
                    System.currentTimeMillis() - start,
                    b.countDocuments(new Document("level", "PROVINCE")), b.countDocuments(new Document("level", "COMMUNE")),
                    mongo.getCollection(LANDMARKS).countDocuments(), mongo.getCollection(LAYER_CONFIGS).countDocuments());
        } catch (RuntimeException e) {
            log.warn("Không đếm được dữ liệu sau seed: {}", e.getMessage());
        }
    }

    private void step(String name, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.error("Seed '{}' lỗi, bỏ qua để service vẫn khởi động: {}", name, e.toString());
        }
    }

    // ---------------------------------------------------------------- index & collection

    void ensureCollectionsAndIndexes() {
        MongoDatabase db = mongo.getDb();
        Set<String> names = db.listCollectionNames().into(new HashSet<>());
        if (!names.contains(GRID_DATA)) {
            db.createCollection(GRID_DATA, new CreateCollectionOptions()
                    .timeSeriesOptions(new TimeSeriesOptions("observedAt").metaField("meta")
                            .granularity(TimeSeriesGranularity.MINUTES))
                    .expireAfter(2_592_000L, TimeUnit.SECONDS));
            log.info("Đã tạo collection time-series {}", GRID_DATA);
        } else {
            Document info = db.listCollections().filter(new Document("name", GRID_DATA)).first();
            if (info != null && !"timeseries".equals(info.getString("type"))) {
                log.warn("{} đã tồn tại nhưng không phải time-series (type={})", GRID_DATA, info.getString("type"));
            }
        }
        ensureIndex(BOUNDARIES, new Document("geometry", "2dsphere"), new IndexOptions().name("geo_boundaries_geometry"));
        ensureIndex(BOUNDARIES, new Document("parentCode", 1).append("level", 1), new IndexOptions().name("ix_boundaries_parent"));
        ensureIndex(BOUNDARIES, new Document("searchName", 1), new IndexOptions().name("ix_boundaries_search"));
        ensureIndex(BOUNDARIES, new Document("level", 1), new IndexOptions().name("ix_boundaries_level"));
        ensureIndex(GRID_POINTS, new Document("location", "2dsphere"), new IndexOptions().name("geo_grid_location"));
        ensureIndex(GRID_POINTS, new Document("regionCode", 1), new IndexOptions().name("ix_grid_region"));
        ensureIndex(GRID_DATA, new Document("meta.gridId", 1).append("observedAt", -1), new IndexOptions().name("ix_grid_data_point_time"));
        ensureIndex(LOCATION_CONTEXTS, new Document("location", "2dsphere"), new IndexOptions().name("geo_location_ctx"));
        ensureIndex(LOCATION_CONTEXTS, new Document("userId", 1).append("updatedAt", -1), new IndexOptions().name("ix_location_user"));
        ensureIndex(LOCATION_CONTEXTS, new Document("sessionId", 1), new IndexOptions().name("ix_location_session").sparse(true));
        ensureIndex(LOCATION_CONTEXTS, new Document("updatedAt", 1),
                new IndexOptions().name("ttl_location_ctx").expireAfter(2_592_000L, TimeUnit.SECONDS));
        ensureIndex(LANDMARKS, new Document("location", "2dsphere"), new IndexOptions().name("geo_landmarks_location"));
        ensureIndex(LANDMARKS, new Document("searchName", 1), new IndexOptions().name("ix_landmarks_search"));
        ensureIndex(JOB_LOCKS, new Document("createdAt", 1),
                new IndexOptions().name("ttl_job_locks").expireAfter(172_800L, TimeUnit.SECONDS));
    }

    /** Tạo index nếu chưa có index cùng tên; index trùng key khác tên hoặc khác option chỉ ghi cảnh báo. */
    void ensureIndex(String collection, Document keys, IndexOptions options) {
        MongoCollection<Document> coll = mongo.getCollection(collection);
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

    // ---------------------------------------------------------------- ranh giới

    void upsertProvinces() {
        String version = resourceVersion(PROVINCES_PIP);
        if (upToDate("PROVINCE", version, catalog.provinces().size())) {
            log.info("Ranh giới tỉnh đã đúng phiên bản {}, bỏ qua", version);
            return;
        }
        List<WriteModel<Document>> ops = new ArrayList<>();
        List<String> codes = new ArrayList<>();
        readFeatures(PROVINCES_PIP, f -> {
            String code = f.path("properties").path("code").asText();
            UnitCatalog.ProvinceInfo p = catalog.province(code).orElse(null);
            if (p == null) {
                log.warn("Tỉnh {} có trong provinces-pip nhưng không có trong provinces.geojson, bỏ qua", code);
                return;
            }
            Document set = new Document("geometry", Document.parse(f.path("geometry").toString()))
                    .append("bbox", toList(p.bbox()))
                    .append("centroid", point(p.lon(), p.lat()))
                    .append("level", "PROVINCE")
                    .append("unitType", p.unitType())
                    .append("parentCode", null)
                    .append("fullName", p.fullName())
                    .append("region", p.region())
                    .append("effectiveFrom", EFFECTIVE_FROM)
                    .append("source", SOURCE_PROVINCE)
                    .append("sourceVersion", version);
            Document setOnInsert = new Document("name", p.name())
                    .append("searchName", TextNormalizer.toSearchName(p.name()))
                    .append("areaKm2", p.areaKm2())
                    .append("population", p.population())
                    .append("headquarters", p.headquarters())
                    .append("mergedFrom", p.mergedFrom());
            ops.add(new UpdateOneModel<>(new Document("_id", code),
                    new Document("$set", set).append("$setOnInsert", setOnInsert), new UpdateOptions().upsert(true)));
            codes.add(code);
        });
        BulkStats stats = bulk(BOUNDARIES, ops, codes);
        log.info("Ranh giới tỉnh: {} feature, upsert {}, cập nhật {}, bị từ chối {}", ops.size(), stats.upserted, stats.modified, stats.rejected);
    }

    void upsertCommunes() {
        String version = resourceVersion(COMMUNES_PIP);
        if (upToDate("COMMUNE", version, catalog.communes().size())) {
            log.info("Ranh giới xã đã đúng phiên bản {}, bỏ qua", version);
            return;
        }
        List<WriteModel<Document>> ops = new ArrayList<>();
        List<String> codes = new ArrayList<>();
        BulkStats total = new BulkStats();
        int[] features = {0};
        readFeatures(COMMUNES_PIP, f -> {
            JsonNode props = f.path("properties");
            String code = props.path("code").asText();
            UnitCatalog.CommuneInfo c = catalog.commune(code).orElse(null);
            if (c == null) {
                log.warn("Xã {} có trong communes-pip nhưng không có trong communes/*.geojson, bỏ qua", code);
                return;
            }
            Document set = new Document("name", c.name())
                    .append("fullName", c.fullName())
                    .append("searchName", TextNormalizer.toSearchName(c.name()))
                    .append("level", "COMMUNE")
                    .append("unitType", c.unitType())
                    .append("parentCode", c.provinceCode())
                    .append("geometry", Document.parse(f.path("geometry").toString()))
                    .append("centroid", point(c.lon(), c.lat()))
                    .append("areaKm2", c.areaKm2())
                    .append("mergedFrom", List.of())
                    .append("effectiveFrom", EFFECTIVE_FROM)
                    .append("source", SOURCE_COMMUNE)
                    .append("sourceVersion", version);
            if (c.bbox() != null) {
                set.append("bbox", toList(c.bbox()));
            }
            ops.add(new UpdateOneModel<>(new Document("_id", code), new Document("$set", set), new UpdateOptions().upsert(true)));
            codes.add(code);
            features[0]++;
            if (ops.size() >= BATCH) {
                total.add(bulk(BOUNDARIES, ops, codes));
                ops.clear();
                codes.clear();
            }
        });
        total.add(bulk(BOUNDARIES, ops, codes));
        log.info("Ranh giới xã: {} feature, upsert {}, cập nhật {}, bị từ chối {}", features[0], total.upserted, total.modified, total.rejected);
    }

    // ---------------------------------------------------------------- địa danh, lớp bản đồ, nguồn

    void seedLandmarks() {
        List<WriteModel<Document>> ops = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        try (InputStream in = new ClassPathResource("geo/landmarks.json").getInputStream()) {
            for (JsonNode l : mapper.readTree(in)) {
                String id = l.path("id").asText();
                Document doc = new Document("_id", id)
                        .append("name", l.path("name").asText())
                        .append("searchName", TextNormalizer.toSearchName(l.path("name").asText()))
                        .append("category", l.path("category").asText())
                        .append("description", l.path("description").asText(null))
                        .append("location", point(l.path("lon").asDouble(), l.path("lat").asDouble()))
                        .append("provinceCode", l.path("provinceCode").asText(null))
                        .append("provinceName", l.path("provinceName").asText(null))
                        .append("communeCode", l.path("communeCode").asText(null))
                        .append("coordSource", l.path("coordSource").asText(null))
                        .append("source", "service1/geo/landmarks.json")
                        .append("updatedAt", new Date());
                ops.add(new ReplaceOneModel<>(new Document("_id", id), doc, new ReplaceOptions().upsert(true)));
                ids.add(id);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Không đọc được geo/landmarks.json", e);
        }
        BulkStats stats = bulk(LANDMARKS, ops, ids);
        log.info("Địa danh: {} bản ghi, thêm mới {}, bị từ chối {}", ops.size(), stats.upserted, stats.rejected);
    }

    /** Chỉ thêm lớp còn thiếu ($setOnInsert): không ghi đè cấu hình quản trị viên đã sửa. */
    void seedLayerConfigs() {
        List<WriteModel<Document>> ops = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (LayerConfigService.Layer layer : LayerConfigService.DEFAULTS) {
            Document doc = new Document("displayName", layer.label())
                    .append("metricField", layer.metricField())
                    .append("unit", layer.unit())
                    .append("stops", layer.stops().stream().map(s -> List.of(s.get(0), s.get(1))).toList())
                    .append("ticks", layer.ticks())
                    .append("sortOrder", layer.sortOrder())
                    .append("active", true)
                    .append("updatedAt", new Date());
            ops.add(new UpdateOneModel<>(new Document("_id", layer.key()), new Document("$setOnInsert", doc),
                    new UpdateOptions().upsert(true)));
            ids.add(layer.key());
        }
        BulkStats stats = bulk(LAYER_CONFIGS, ops, ids);
        if (stats.upserted > 0) {
            log.info("Đã thêm {} cấu hình lớp bản đồ mặc định", stats.upserted);
        }
    }

    void seedDataSource() {
        Date now = new Date();
        Document setOnInsert = new Document("name", "Open-Meteo Forecast API")
                .append("type", "EXTERNAL_API")
                .append("connectionMethod", "REST")
                .append("endpointUrl", "https://api.open-meteo.com/v1/forecast")
                .append("coverageArea", "Toàn cầu")
                .append("status", "ACTIVE")
                .append("lastSyncAt", null)
                .append("createdAt", now)
                .append("updatedAt", now);
        mongo.getCollection(DATA_SOURCES).updateOne(new Document("_id", "OPEN_METEO"),
                new Document("$setOnInsert", setOnInsert), new UpdateOptions().upsert(true));
    }

    void syncProvinceNames() {
        Map<String, String> names = new HashMap<>();
        for (Document d : mongo.getCollection(BOUNDARIES).find(new Document("level", "PROVINCE"))
                .projection(new Document("name", 1))) {
            names.put(d.getString("_id"), d.getString("name"));
        }
        catalog.updateProvinceNames(names);
    }

    // ---------------------------------------------------------------- tiện ích

    /** Đã có đủ bản ghi mang đúng phiên bản dữ liệu (hash file PIP) thì không ghi lại (khởi động nhanh). */
    private boolean upToDate(String level, String version, int expected) {
        long current = mongo.getCollection(BOUNDARIES).countDocuments(new Document("level", level).append("sourceVersion", version));
        return expected > 0 && current >= expected;
    }

    private static String resourceVersion(String path) {
        try (InputStream in = new ClassPathResource(path).getInputStream()) {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(in.readAllBytes());
            return java.util.HexFormat.of().formatHex(digest).substring(0, 16);
        } catch (IOException | java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("Không đọc được " + path, e);
        }
    }

    private void readFeatures(String path, java.util.function.Consumer<JsonNode> consumer) {
        try (InputStream in = GeoJsonGeometries.open(new ClassPathResource(path))) {
            UnitCatalog.forEachFeature(mapper, in, consumer);
        } catch (IOException e) {
            throw new IllegalStateException("Không đọc được " + path, e);
        }
    }

    /** Bulk không thứ tự: bản ghi bị Mongo từ chối (vd. hình học không hợp lệ) chỉ bị ghi log, các bản ghi khác vẫn ghi. */
    private BulkStats bulk(String collection, List<WriteModel<Document>> ops, List<String> ids) {
        BulkStats stats = new BulkStats();
        if (ops.isEmpty()) {
            return stats;
        }
        try {
            var result = mongo.getCollection(collection).bulkWrite(ops, new BulkWriteOptions().ordered(false));
            stats.upserted = result.getUpserts().size();
            stats.modified = result.getModifiedCount();
        } catch (MongoBulkWriteException e) {
            stats.upserted = e.getWriteResult().getUpserts().size();
            stats.modified = e.getWriteResult().getModifiedCount();
            stats.rejected = e.getWriteErrors().size();
            Function<BulkWriteError, String> idOf = err -> err.getIndex() < ids.size() ? ids.get(err.getIndex()) : "?";
            for (BulkWriteError err : e.getWriteErrors()) {
                String msg = err.getMessage();
                log.warn("{}: bản ghi {} bị từ chối (code {}): {}", collection, idOf.apply(err), err.getCode(),
                        msg.length() > 300 ? msg.substring(0, 300) + "..." : msg);
            }
        }
        return stats;
    }

    private static Document point(double lon, double lat) {
        return new Document("type", "Point").append("coordinates", List.of(lon, lat));
    }

    private static List<Double> toList(double[] values) {
        return values == null ? null : Arrays.stream(values).boxed().toList();
    }

    private static final class BulkStats {
        int upserted;
        int modified;
        int rejected;

        void add(BulkStats o) {
            upserted += o.upserted;
            modified += o.modified;
            rejected += o.rejected;
        }
    }
}
