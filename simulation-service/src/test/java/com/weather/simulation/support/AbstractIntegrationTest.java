package com.weather.simulation.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.TimeSeriesGranularity;
import com.mongodb.client.model.TimeSeriesOptions;
import com.weather.security.jwt.JwtTokenProvider;
import jakarta.annotation.PreDestroy;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Nền cho test tích hợp: MongoDB cục bộ DB tạm wf_test_sim_&lt;random&gt; (drop khi đóng context), ai-engine giả
 * ({@link AiEngineStub}), service1 / service2 giả cho job nội bộ ({@link JobServiceStub}, qua SimpleDiscoveryClient),
 * thư mục xuất file tạm. Mỗi test bắt đầu với dữ liệu sạch (trừ vùng khí hậu seed lúc khởi động) và 3 tỉnh mẫu.
 */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "app.ai-engine.health-cache-ttl=0s",
        "app.ai-engine.retries=0",
        "app.ai-engine.retry-backoff=0s",
        "app.simulation.region-cache-ttl=0s",
        "app.simulation.stale-check-cron=-",
        "app.exports.cleanup-cron=-"
})
@AutoConfigureMockMvc
@Import(AbstractIntegrationTest.DropTestDatabase.class)
public abstract class AbstractIntegrationTest {

    /**
     * DB tạm; -Dsim.test.db=wf_test_sim_xxx dùng DB đã khởi tạo sẵn bằng database/mongodb/02_init_weather_db.js (kiểm tra
     * document khớp validator). DB luôn bị drop khi đóng context.
     */
    public static final String DB_NAME = dbName();
    public static final AiEngineStub ENGINE = AiEngineStub.start();
    public static final JobServiceStub SERVICE1 = JobServiceStub.start(
            Set.of("OPEN_METEO", "OPEN_METEO_MARINE", "OPEN_METEO_FLOOD", "GDACS"));
    public static final JobServiceStub SERVICE2 = JobServiceStub.start(Set.of("OPEN_METEO_ARCHIVE"));
    public static final Path EXPORT_DIR = tempDir();

    protected static final String RESEARCHER_ID = "64b0000000000000000000a1";
    protected static final String OTHER_RESEARCHER_ID = "64b0000000000000000000a2";
    protected static final String ADMIN_ID = "64b0000000000000000000ad";
    protected static final String USER_ID = "64b0000000000000000000u1";

    /** Collection giữ nguyên giữa các test. */
    private static final Set<String> KEEP = Set.of("meteorological_zones");

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected MongoTemplate mongo;

    @Autowired
    protected JwtTokenProvider jwt;

    @Autowired
    protected ObjectMapper json;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> "mongodb://localhost:27017/" + DB_NAME);
        registry.add("app.ai-engine.base-url", ENGINE::baseUrl);
        registry.add("app.exports.dir", () -> EXPORT_DIR.toString());
        registry.add("spring.cloud.discovery.client.simple.instances.service1[0].uri", SERVICE1::baseUrl);
        registry.add("spring.cloud.discovery.client.simple.instances.service2[0].uri", SERVICE2::baseUrl);
    }

    @BeforeEach
    void resetState() {
        ENGINE.reset();
        SERVICE1.reset();
        SERVICE2.reset();
        Set<String> names = mongo.getDb().listCollectionNames().into(new HashSet<>());
        for (String name : names) {
            if (!KEEP.contains(name) && !name.startsWith("system.")) {
                mongo.getCollection(name).deleteMany(new Document());
            }
        }
        if (!names.contains("observed_weather_history")) {
            mongo.getDb().createCollection("observed_weather_history", new CreateCollectionOptions()
                    .timeSeriesOptions(new TimeSeriesOptions("observedAt").metaField("meta")
                            .granularity(TimeSeriesGranularity.HOURS)));
        }
        seedProvinces();
    }

    // ---------- Token ----------

    protected String token(String userId, String... roles) {
        return "Bearer " + jwt.generateAccessToken(userId, userId + "@example.com", "Test " + userId, List.of(roles));
    }

    protected String researcher() {
        return token(RESEARCHER_ID, "RESEARCHER");
    }

    protected String otherResearcher() {
        return token(OTHER_RESEARCHER_ID, "RESEARCHER");
    }

    protected String admin() {
        return token(ADMIN_ID, "ADMIN");
    }

    protected String user() {
        return token(USER_ID, "USER");
    }

    // ---------- Dữ liệu mẫu ----------

    /** Hà Nội (01), Hải Phòng (31), TP. Hồ Chí Minh (79) với ranh giới hình chữ nhật, và một phường của Hà Nội. */
    protected void seedProvinces() {
        var coll = mongo.getCollection("administrative_boundaries");
        coll.insertOne(boundary("01", "Hà Nội", "PROVINCE", null, 105.2, 20.5, 106.0, 21.4));
        coll.insertOne(boundary("31", "Hải Phòng", "PROVINCE", null, 106.2, 20.5, 107.0, 21.0));
        coll.insertOne(boundary("79", "TP. Hồ Chí Minh", "PROVINCE", null, 106.4, 10.5, 107.0, 11.2));
        coll.insertOne(boundary("00004", "Ba Đình", "COMMUNE", "01", 105.80, 21.00, 105.87, 21.06));
    }

    private static Document boundary(String id, String name, String level, String parent, double minLon, double minLat,
                                     double maxLon, double maxLat) {
        List<List<Double>> ring = List.of(List.of(minLon, minLat), List.of(maxLon, minLat), List.of(maxLon, maxLat),
                List.of(minLon, maxLat), List.of(minLon, minLat));
        return new Document("_id", id)
                .append("name", name)
                .append("searchName", name.toLowerCase())
                .append("level", level)
                .append("unitType", "PROVINCE".equals(level) ? "Tỉnh" : "Phường")
                .append("parentCode", parent)
                .append("geometry", new Document("type", "Polygon").append("coordinates", List.of(ring)))
                .append("centroid", new Document("type", "Point")
                        .append("coordinates", List.of((minLon + maxLon) / 2, (minLat + maxLat) / 2)));
    }

    /** Một quan trắc giờ (time-series observed_weather_history). */
    protected void insertObserved(String regionCode, Instant time, double temp) {
        mongo.getCollection("observed_weather_history").insertOne(new Document("observedAt", Date.from(time))
                .append("meta", new Document("regionCode", regionCode).append("granularity", "HOURLY")
                        .append("sourceCode", "OPEN_METEO_ARCHIVE"))
                .append("metrics", new Document("temp", temp).append("humidity", 75.0).append("precipitation", 0.5)
                        .append("windSpeed", 2.5).append("pressure", 1008.0).append("cloudCover", 55.0))
                .append("metricsVersion", 2));
    }

    /** Một bản ai_model_versions, trả id hex. */
    protected String insertModel(String name, String version, String purpose, String status) {
        Document d = new Document("name", name).append("version", version).append("purpose", purpose)
                .append("status", status).append("artifactPath", "/models/" + name + "/" + version)
                .append("deployedAt", "DEPLOYED".equals(status) ? new Date() : null)
                .append("createdAt", new Date());
        mongo.getCollection("ai_model_versions").insertOne(d);
        return d.getObjectId("_id").toHexString();
    }

    // ---------- Tiện ích ----------

    protected JsonNode body(MvcResult result) throws IOException {
        return json.readTree(result.getResponse().getContentAsByteArray());
    }

    protected String toJson(Object value) throws IOException {
        return json.writeValueAsString(value);
    }

    /** Chờ tới khi {@code check} trả true (tối đa {@code timeout}). */
    protected static void await(Supplier<Boolean> check, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(check.get())) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Hết thời gian chờ điều kiện");
    }

    protected static Map<String, Object> map(Object... kv) {
        java.util.LinkedHashMap<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put((String) kv[i], kv[i + 1]);
        }
        return m;
    }

    private static String dbName() {
        String override = System.getProperty("sim.test.db");
        if (override != null && override.startsWith("wf_test_sim_")) {
            return override;
        }
        return "wf_test_sim_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("wf_test_sim_exports");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @TestConfiguration
    static class DropTestDatabase {

        @Bean
        DbDropper dbDropper(MongoTemplate mongo) {
            if (!mongo.getDb().getName().startsWith("wf_test_sim_")) {
                throw new IllegalStateException("Test chỉ được chạy trên DB wf_test_sim_*: " + mongo.getDb().getName());
            }
            return new DbDropper(mongo.getDb().getName());
        }
    }

    static class DbDropper {
        private final String name;

        DbDropper(String name) {
            this.name = name;
        }

        @PreDestroy
        void drop() {
            try (MongoClient client = MongoClients.create("mongodb://localhost:27017")) {
                client.getDatabase(name).drop();
            }
        }
    }
}
