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

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Không tải được khóa công khai của Google (JWK Set) -> 503 auth.google.unavailable (lỗi phía máy chủ, khác 401 của token sai).
 * MongoDB local, database riêng wf_test_auth_&lt;random&gt;, xóa sau khi xong.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GoogleTokenLoginUnavailableTest {

    private static final String MONGO_BASE = "mongodb://localhost:27017";
    private static final String DB_NAME = "wf_test_auth_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        registry.add("spring.data.mongodb.uri", () -> MONGO_BASE + "/" + DB_NAME);
        registry.add("app.google-id-token.allowed-audiences", () -> "web-client.apps.googleusercontent.com");
        registry.add("app.google-id-token.jwk-set-uri", () -> "http://127.0.0.1:" + closedPort + "/certs");
        registry.add("app.google-id-token.connect-timeout", () -> "1s");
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
    void unreachableGoogleKeysReturn503() throws Exception {
        mvc.perform(post(GoogleTokenSamples.URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"idToken\":\"" + GoogleTokenSamples.unsignedLooking() + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("auth.google.unavailable"));
    }

    /** Token có cấu trúc JWT hợp lệ (header RS256 + kid) để decoder phải đi tải khóa công khai. */
    static final class GoogleTokenSamples {

        static final String URL = "/api/v1/auth/oauth2/google/token";

        private GoogleTokenSamples() {
        }

        static String unsignedLooking() {
            Base64.Encoder b64 = Base64.getUrlEncoder().withoutPadding();
            String header = b64.encodeToString("{\"alg\":\"RS256\",\"kid\":\"k1\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
            String payload = b64.encodeToString("{\"iss\":\"https://accounts.google.com\",\"sub\":\"1\"}"
                    .getBytes(StandardCharsets.UTF_8));
            return header + "." + payload + "." + b64.encodeToString("sig".getBytes(StandardCharsets.UTF_8));
        }
    }
}
