package com.weather.chatbot;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.weather.chatbot.component.RuleBasedResponder;
import com.weather.chatbot.model.ChatConversation;
import com.weather.security.jwt.JwtTokenProvider;
import com.weather.security.jwt.JwtUserPrincipal;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Sinh câu trả lời THẬT của hệ thống cho câu hỏi ngữ cảnh của các câu hỏi tiếp (bộ 2.000 câu chỉ có câu người dùng hỏi trước,
 * không có câu bot trả lời; chatbot thật luôn có). Chạy đúng luồng luật của chatbot (RuleBasedResponder, câu mẫu, không LLM,
 * không agent) với số liệu thật của service1 / service2 đang chạy (qua Eureka). Không ghi gì vào weather_db: danh mục địa giới
 * được chép sang DB tạm wf_test_ctx_* (xóa khi xong), hội thoại chỉ ở bộ nhớ.
 * <p>Chỉ chạy khi có -Dchatbot.export.context.in=&lt;file câu hỏi, mỗi dòng một câu&gt; và
 * -Dchatbot.export.context.out=&lt;file kết quả TSV: câu hỏi \t câu trả lời (xuống dòng thay bằng \n)&gt;.
 * Cần registry, config-service, hazelcast, service2, service1 đang chạy. Xem ai-training/chatbot/README.md.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.register-with-eureka=false",
        "app.llm.enabled=false",
        "app.chat.agent.enabled=false",
        "app.chat.agent.local-enabled=false"
})
@EnabledIfSystemProperty(named = "chatbot.export.context.in", matches = ".+")
class ContextReplyExportTest {

    private static final String SOURCE_DB = "weather_db";
    private static final long PAUSE_MS = 1_500;
    private static final String TEST_DB = "wf_test_ctx_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    private static final boolean ENABLED = System.getProperty("chatbot.export.context.in") != null
            && System.getProperty("chatbot.export.context.out") != null;

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        if (ENABLED) {
            // Chép danh mục địa giới (bỏ hình học) từ weather_db sang DB tạm; weather_db chỉ bị đọc.
            try (MongoClient client = MongoClients.create("mongodb://localhost:27017")) {
                client.getDatabase(SOURCE_DB).getCollection("administrative_boundaries").aggregate(List.of(
                        new Document("$project", new Document("geometry", 0)),
                        new Document("$out", new Document("db", TEST_DB).append("coll", "administrative_boundaries"))))
                        .toCollection();
            }
        }
        registry.add("spring.data.mongodb.uri", () -> "mongodb://localhost:27017/" + TEST_DB);
    }

    @Autowired
    private RuleBasedResponder responder;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @AfterAll
    static void dropTestDb() {
        try (MongoClient client = MongoClients.create("mongodb://localhost:27017")) {
            client.getDatabase(TEST_DB).drop();
        }
    }

    @Test
    void xuat_cau_tra_loi_that_cho_cau_hoi_ngu_canh() throws Exception {
        assumeTrue(ENABLED);
        JwtUserPrincipal user = new JwtUserPrincipal("context-export", "context-export@localhost", "Xuất ngữ cảnh",
                List.of("RESEARCHER"));
        String bearer = "Bearer " + jwtTokenProvider.generateAccessToken(user.userId(), user.email(), user.fullName(),
                user.roles());
        List<String> out = new ArrayList<>();
        out.add("# Sinh lúc " + Instant.now() + " bằng ContextReplyExportTest (luồng luật, câu mẫu, số liệu thật)");
        for (String question : Files.readAllLines(Path.of(System.getProperty("chatbot.export.context.in")),
                StandardCharsets.UTF_8)) {
            if (question.isBlank()) {
                continue;
            }
            ChatConversation conversation = ChatConversation.builder().id("export").userId(user.userId()).build();
            String reply = responder.respond(user, bearer, conversation, List.of(), question.trim(), "vi").content();
            out.add(question.trim() + "\t" + reply.replace("\r", "").replace("\n", "\\n").replace("\t", " "));
            // Giới hạn tốc độ của service1 / service2 theo người dùng (HTTP 429 làm câu trả lời thành "chưa lấy được dữ liệu").
            Thread.sleep(PAUSE_MS);
        }
        Path target = Path.of(System.getProperty("chatbot.export.context.out"));
        if (target.getParent() != null) {
            Files.createDirectories(target.getParent());
        }
        Files.write(target, out, StandardCharsets.UTF_8);
    }
}
