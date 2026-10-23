package com.weather.authen;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Chưa cấu hình client ID nào (client Web còn giá trị mẫu your-..., không khai báo allowed-audiences) -> đăng nhập Google từ
 * mobile trả 503 auth.google.notConfigured. MongoDB local, database riêng wf_test_auth_&lt;random&gt;, xóa sau khi xong.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GoogleTokenLoginNotConfiguredTest {

    private static final String MONGO_BASE = "mongodb://localhost:27017";
    private static final String DB_NAME = "wf_test_auth_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> MONGO_BASE + "/" + DB_NAME);
        registry.add("spring.security.oauth2.client.registration.google.client-id", () -> "your-google-client-id");
        registry.add("app.google-id-token.allowed-audiences", () -> "");
    }

    @AfterAll
    static void dropDatabase() {
        try (MongoClient client = MongoClients.create(MONGO_BASE)) {
            client.getDatabase(DB_NAME).drop();
        }
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void notConfiguredReturns503() throws Exception {
        mvc.perform(post(GoogleTokenLoginUnavailableTest.GoogleTokenSamples.URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + GoogleTokenLoginUnavailableTest.GoogleTokenSamples.unsignedLooking() + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("auth.google.notConfigured"));
    }
}
