package com.weather.service1.support;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.weather.security.jwt.JwtTokenProvider;
import jakarta.annotation.PreDestroy;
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

import java.util.List;
import java.util.UUID;

/**
 * Nền cho test tích hợp: MongoDB cục bộ với DB tạm wf_test_s1_&lt;random&gt; (bị drop khi context đóng),
 * Hazelcast tắt, mọi nguồn ngoài (kể cả Open-Meteo Marine / Flood, GDACS) trỏ về {@link StubServer}, scheduler thời tiết tắt. service2 được tìm qua
 * SimpleDiscoveryClient (instance "service2" = stub) để đi đúng đường RestClient @LoadBalanced. Người dùng đăng nhập: access token
 * thật ký bằng jwt.secret của test ({@link #bearer(String, String...)}), không dùng header X-User-*.
 */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.hazelcast.HazelcastAutoConfiguration",
        "app.cache.hazelcast-enabled=false",
        "app.weather.scheduler-enabled=false",
        "app.weather.startup-fetch=false",
        "app.weather.retries=0",
        "app.geo.photon.requests-per-second=100",
        "app.geo.nominatim.requests-per-second=100",
        "app.advisory.forecast-service.retries=0",
        "app.advisory.forecast-service.request-delay=0s",
        "app.marine.retries=0",
        "app.flood.retries=0",
        "app.flood.request-delay=0s",
        "app.storm.retries=0",
        "app.storm.request-delay=0s"
})
@AutoConfigureMockMvc
@Import(AbstractIntegrationTest.DropTestDatabase.class)
public abstract class AbstractIntegrationTest {

    public static final String DB_NAME = "wf_test_s1_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    public static final StubServer STUB = StubServer.start();
    protected static final String AUTHORIZATION = "Authorization";

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected MongoTemplate mongo;

    @Autowired
    protected JwtTokenProvider jwt;

    /** Giá trị header Authorization cho người dùng {@code userId} với các vai trò {@code roles} (không truyền: USER). */
    protected String bearer(String userId, String... roles) {
        List<String> list = roles == null || roles.length == 0 ? List.of("USER") : List.of(roles);
        return "Bearer " + jwt.generateAccessToken(userId, userId + "@example.com", userId, list);
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> "mongodb://localhost:27017/" + DB_NAME);
        registry.add("app.weather.open-meteo-url", () -> STUB.baseUrl() + "/om/v1/forecast");
        registry.add("app.air-quality.url", () -> STUB.baseUrl() + "/aq/v1/air-quality");
        registry.add("app.marine.url", () -> STUB.baseUrl() + "/marine/v1/marine");
        registry.add("app.flood.url", () -> STUB.baseUrl() + "/flood/v1/flood");
        registry.add("app.storm.event-list-url", () -> STUB.baseUrl() + "/gdacs/events");
        registry.add("app.storm.track-url",
                () -> STUB.baseUrl() + "/gdacs/track/{eventId}/geojson_{eventId}_{episodeId}.geojson");
        registry.add("app.geo.photon.base-url", () -> STUB.baseUrl() + "/photon");
        registry.add("app.geo.nominatim.base-url", () -> STUB.baseUrl() + "/nominatim");
        registry.add("app.map.basemap.light-style-url", () -> STUB.baseUrl() + "/ofm/styles/positron");
        registry.add("app.map.basemap.dark-style-url", () -> STUB.baseUrl() + "/ofm/styles/dark");
        registry.add("spring.cloud.discovery.client.simple.instances.service2[0].uri", STUB::baseUrl);
        registry.add("app.news.feeds[0].source", () -> "VOH");
        registry.add("app.news.feeds[0].url", () -> STUB.baseUrl() + "/news/voh");
        registry.add("app.news.feeds[0].filter-by-keyword", () -> "false");
        registry.add("app.news.feeds[1].source", () -> "Báo Nhân Dân");
        registry.add("app.news.feeds[1].url", () -> STUB.baseUrl() + "/news/nhandan");
        registry.add("app.news.feeds[1].filter-by-keyword", () -> "true");
    }

    /** Drop DB tạm khi context test đóng (cuối JVM), kể cả khi test lỗi. */
    @TestConfiguration
    static class DropTestDatabase {

        @Bean
        DbDropper dbDropper(MongoTemplate mongo) {
            if (!mongo.getDb().getName().startsWith("wf_test_s1_")) {
                throw new IllegalStateException("Test chỉ được chạy trên DB wf_test_s1_*: " + mongo.getDb().getName());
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
