package com.weather.authen;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Quy ước mã lỗi xác thực: access token hết hạn -> 403 auth.token.expired; thiếu / sai token -> 401 error.unauthorized;
 * endpoint public (đăng nhập, đăng ký...) vẫn chạy khi client còn gửi token đã hết hạn.
 * Chạy trên MongoDB local với database riêng wf_test_auth_&lt;random&gt;, xóa sau khi xong.
 */
@SpringBootTest
@AutoConfigureMockMvc
class TokenExpiryIntegrationTest {

    private static final String MONGO_BASE = "mongodb://localhost:27017";
    private static final String DB_NAME = "wf_test_auth_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private static final String ME = "/api/v1/auth/me";

    @DynamicPropertySource
    static void mongoProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> MONGO_BASE + "/" + DB_NAME);
    }

    @AfterAll
    static void dropDatabase() {
        try (MongoClient client = MongoClients.create(MONGO_BASE)) {
            client.getDatabase(DB_NAME).drop();
        }
    }

    @Autowired
    private MockMvc mvc;

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.issuer:weather-forecast-authen}")
    private String issuer;

    @Test
    void expiredTokenIsForbiddenOtherFailuresAreUnauthorized() throws Exception {
        mvc.perform(get(ME).header("Authorization", "Bearer " + token(secret, -60_000)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("auth.token.expired"))
                .andExpect(jsonPath("$.message").value("Phiên đăng nhập đã hết hạn, vui lòng làm mới token"));
        mvc.perform(get(ME).header("Authorization", "Bearer " + token(secret, -60_000)).header("Accept-Language", "en"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Your session has expired, please refresh the token"));

        mvc.perform(get(ME)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("error.unauthorized"));
        mvc.perform(get(ME).header("Authorization", "Bearer abc.def.ghi"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("error.unauthorized"));
        // Sai chữ ký (kể cả đã hết hạn) là token sai -> 401, không lộ thông tin hết hạn.
        mvc.perform(get(ME).header("Authorization",
                        "Bearer " + token("ANOTHER_SECRET_KEY_FOR_UNIT_TESTS_AT_LEAST_32_BYTES", -60_000)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("error.unauthorized"));
    }

    @Test
    void publicEndpointsIgnoreExpiredToken() throws Exception {
        // Đăng nhập với tài khoản không tồn tại: lỗi nghiệp vụ của đăng nhập, không phải lỗi token hết hạn.
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + token(secret, -60_000))
                        .content("{\"identifier\":\"nobody@example.com\",\"password\":\"Abcdef12\"}"))
                .andExpect(jsonPath("$.code").value(org.hamcrest.Matchers.not("auth.token.expired")));
        mvc.perform(get("/api/v1/auth/providers").header("Authorization", "Bearer " + token(secret, -60_000)))
                .andExpect(status().isOk());
    }

    private String token(String key, long ttlMillis) {
        long now = System.currentTimeMillis();
        return Jwts.builder()
                .setSubject("user-123")
                .setIssuer(issuer)
                .claim("email", "a@b.vn")
                .claim("roles", List.of("USER"))
                .setIssuedAt(new Date(now - 120_000))
                .setExpiration(new Date(now + ttlMillis))
                .signWith(Keys.hmacShaKeyFor(key.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();
    }
}
