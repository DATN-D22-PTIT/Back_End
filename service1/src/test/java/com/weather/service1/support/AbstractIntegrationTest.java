package com.weather.service1.support;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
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

import java.util.UUID;

/**
 * Nền cho test tích hợp: MongoDB cục bộ với DB tạm wf_test_s1_&lt;random&gt; (bị drop khi context đóng),
 * Hazelcast tắt, mọi nguồn ngoài trỏ về {@link StubServer}, scheduler thời tiết tắt.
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
        "app.geo.nominatim.requests-per-second=100"
})
@AutoConfigureMockMvc
@Import(AbstractIntegrationTest.DropTestDatabase.class)
public abstract class AbstractIntegrationTest {

    public static final String DB_NAME = "wf_test_s1_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    public static final StubServer STUB = StubServer.start();

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected MongoTemplate mongo;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> "mongodb://localhost:27017/" + DB_NAME);
        registry.add("app.weather.open-meteo-url", () -> STUB.baseUrl() + "/om/v1/forecast");
        registry.add("app.geo.photon.base-url", () -> STUB.baseUrl() + "/photon");
        registry.add("app.geo.nominatim.base-url", () -> STUB.baseUrl() + "/nominatim");
        registry.add("app.map.basemap.light-style-url", () -> STUB.baseUrl() + "/ofm/styles/positron");
        registry.add("app.map.basemap.dark-style-url", () -> STUB.baseUrl() + "/ofm/styles/dark");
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
