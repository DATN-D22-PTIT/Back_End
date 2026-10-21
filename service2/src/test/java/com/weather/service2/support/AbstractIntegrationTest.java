package com.weather.service2.support;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.weather.service2.scheduler.ForecastIngestionLogScheduler;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Nền cho test tích hợp: MongoDB cục bộ DB tạm wf_test_s2_&lt;random&gt; (drop khi đóng context), Hazelcast tắt,
 * Open-Meteo trỏ về {@link StubServer}, tắt rate limit + job quan trắc, buộc gọi nguồn mỗi lượt (refresh-window và
 * commune-refresh-window = 0).
 */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.hazelcast.HazelcastAutoConfiguration",
        "app.cache.hazelcast-enabled=false",
        "app.security.rate-limit.enabled=false",
        "app.forecast.observation-enabled=false",
        "app.forecast.retries=0",
        "app.forecast.refresh-window=0s",
        "app.forecast.commune-refresh-window=0s"
})
@AutoConfigureMockMvc
@Import(AbstractIntegrationTest.DropTestDatabase.class)
public abstract class AbstractIntegrationTest {

    public static final String DB_NAME = "wf_test_s2_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    public static final StubServer STUB = StubServer.start();

    @Autowired
    protected MockMvc mvc;

    @Autowired
    protected MongoTemplate mongo;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> "mongodb://localhost:27017/" + DB_NAME);
        registry.add("app.forecast.open-meteo-url", () -> STUB.baseUrl() + "/om/v1/forecast");
        registry.add("app.forecast.archive-url", () -> STUB.baseUrl() + "/om/v1/archive");
    }

    @TestConfiguration
    static class DropTestDatabase {

        @Bean
        DbDropper dbDropper(MongoTemplate mongo) {
            if (!mongo.getDb().getName().startsWith("wf_test_s2_")) {
                throw new IllegalStateException("Test chỉ được chạy trên DB wf_test_s2_*: " + mongo.getDb().getName());
            }
            return new DbDropper(mongo.getDb().getName());
        }

        /**
         * Lịch ghi nhật ký nạp dự báo ghi nốt cửa sổ khi tắt context (@PreDestroy): cho nó phụ thuộc dbDropper để được hủy
         * TRƯỚC khi DB tạm bị drop (không tạo lại DB sau khi đã drop).
         */
        @Bean
        static BeanFactoryPostProcessor flushBeforeDrop() {
            return bf -> {
                for (String name : bf.getBeanNamesForType(ForecastIngestionLogScheduler.class, false, false)) {
                    BeanDefinition def = bf.getBeanDefinition(name);
                    List<String> deps = new ArrayList<>(def.getDependsOn() == null ? List.of() : List.of(def.getDependsOn()));
                    deps.add("dbDropper");
                    def.setDependsOn(deps.toArray(String[]::new));
                }
            };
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
