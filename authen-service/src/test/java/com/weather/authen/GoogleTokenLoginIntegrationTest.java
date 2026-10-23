package com.weather.authen;

import com.jayway.jsonpath.JsonPath;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Đăng nhập Google từ app mobile (POST /api/v1/auth/oauth2/google/token) với ID token ký RSA thật, JWK Set phục vụ bởi HTTP
 * stub cục bộ (thay https://www.googleapis.com/oauth2/v3/certs): token hợp lệ (aud = client Web hoặc iOS) -> cặp token của hệ
 * thống, đăng nhập lại vào đúng tài khoản; trùng email đã xác thực -> liên kết vào tài khoản có sẵn. Quy ước 403 chỉ cho token
 * hết hạn: ID token đúng nhưng hết hạn -> 403 auth.google.idTokenExpired; sai aud / iss / chữ ký / định dạng (kể cả vừa hết hạn
 * vừa sai aud) -> 401 auth.google.idTokenInvalid; tài khoản bị khóa -> 401 auth.account.locked; thiếu idToken -> 400. Mọi lần
 * bị từ chối ghi nhật ký LOGIN thất bại.
 * Chạy trên MongoDB local với database riêng wf_test_auth_&lt;random&gt;, xóa sau khi xong.
 */
@SpringBootTest
@AutoConfigureMockMvc
class GoogleTokenLoginIntegrationTest {

    private static final String MONGO_BASE = "mongodb://localhost:27017";
    private static final String DB_NAME = "wf_test_auth_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    private static final String URL = "/api/v1/auth/oauth2/google/token";
    private static final String GOOGLE_ISSUER = "https://accounts.google.com";
    private static final String WEB_CLIENT = "web-client.apps.googleusercontent.com";
    private static final String IOS_CLIENT = "ios-client.apps.googleusercontent.com";

    private static final RSAKey GOOGLE_KEY = rsaKey("google-key");
    private static final RSAKey OTHER_KEY = rsaKey("other-key");
    private static HttpServer jwksServer;

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) throws IOException {
        jwksServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] body = new JWKSet(GOOGLE_KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        jwksServer.createContext("/certs", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        jwksServer.start();
        registry.add("spring.data.mongodb.uri", () -> MONGO_BASE + "/" + DB_NAME);
        registry.add("app.google-id-token.jwk-set-uri",
                () -> "http://127.0.0.1:" + jwksServer.getAddress().getPort() + "/certs");
        registry.add("app.google-id-token.allowed-audiences", () -> WEB_CLIENT + "," + IOS_CLIENT);
    }

    @AfterAll
    static void cleanup() {
        if (jwksServer != null) {
            jwksServer.stop(0);
        }
        try (MongoClient client = MongoClients.create(MONGO_BASE)) {
            client.getDatabase(DB_NAME).drop();
        }
    }

    @Autowired
    private MockMvc mvc;

    @Test
    void validTokenCreatesAccountAndSignsInAgainToTheSameAccount() throws Exception {
        String email = "mobile.user@gmail.com";
        String firstId = userId(login(token(GOOGLE_KEY, GOOGLE_ISSUER, WEB_CLIENT, "g-100", email, true, 600))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("auth.login.success"))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.email").value(email))
                .andExpect(jsonPath("$.data.user.roles[0]").value("USER"))
                .andExpect(jsonPath("$.data.user.linkedProviders[0]").value("GOOGLE")));

        // Lần sau (token mới, cùng sub) vào đúng tài khoản cũ; iss dạng không có https:// cũng hợp lệ.
        String secondId = userId(login(token(GOOGLE_KEY, "accounts.google.com", WEB_CLIENT, "g-100", email, true, 600))
                .andExpect(status().isOk()));
        assertThat(secondId).isEqualTo(firstId);

        // Token phát cho client iOS (aud = iOS client ID) cũng được chấp nhận.
        login(token(GOOGLE_KEY, GOOGLE_ISSUER, IOS_CLIENT, "g-200", "ios.user@gmail.com", true, 600))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.email").value("ios.user@gmail.com"));
    }

    @Test
    void verifiedEmailLinksToExistingPasswordAccount() throws Exception {
        String email = "has.password@gmail.com";
        String registeredId = userId(mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Nguyễn Văn A\",\"email\":\"" + email
                                + "\",\"password\":\"Abcdef12\",\"confirmPassword\":\"Abcdef12\"}"))
                .andExpect(status().isCreated()));

        String googleId = userId(login(token(GOOGLE_KEY, GOOGLE_ISSUER, WEB_CLIENT, "g-300", email, true, 600))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.hasPassword").value(true)));
        assertThat(googleId).isEqualTo(registeredId);
    }

    @Test
    void expiredTokenIs403() throws Exception {
        login(token(GOOGLE_KEY, GOOGLE_ISSUER, WEB_CLIENT, "g-600", "late.user@gmail.com", true, -600))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("auth.google.idTokenExpired"));
        try (MongoClient client = MongoClients.create(MONGO_BASE)) {
            assertThat(client.getDatabase(DB_NAME).getCollection("audit_logs").countDocuments(new Document("action", "LOGIN")
                    .append("result", "FAILURE").append("errorCode", "auth.google.idTokenExpired"))).isEqualTo(1);
        }
    }

    @Test
    void invalidTokensAreRejectedWith401AndAudited() throws Exception {
        String email = "attacker@gmail.com";
        List<String> rejected = List.of(
                token(GOOGLE_KEY, GOOGLE_ISSUER, "someone-else.apps.googleusercontent.com", "g-400", email, true, 600),
                token(GOOGLE_KEY, "https://evil.example.com", WEB_CLIENT, "g-400", email, true, 600),
                // Vừa hết hạn vừa không dành cho app này: token sai (401), không phải chỉ hết hạn.
                token(GOOGLE_KEY, GOOGLE_ISSUER, "someone-else.apps.googleusercontent.com", "g-400", email, true, -600),
                token(OTHER_KEY, GOOGLE_ISSUER, WEB_CLIENT, "g-400", email, true, 600),
                // Hết hạn nhưng chữ ký giả: chữ ký sai trước -> 401.
                token(OTHER_KEY, GOOGLE_ISSUER, WEB_CLIENT, "g-400", email, true, -600),
                "abc.def.ghi");
        for (String idToken : rejected) {
            login(idToken)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("auth.google.idTokenInvalid"));
        }

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors.idToken").isNotEmpty());

        try (MongoClient client = MongoClients.create(MONGO_BASE)) {
            long audited = client.getDatabase(DB_NAME).getCollection("audit_logs").countDocuments(new Document("action", "LOGIN")
                    .append("result", "FAILURE").append("errorCode", "auth.google.idTokenInvalid"));
            assertThat(audited).isEqualTo(rejected.size());
        }
    }

    @Test
    void lockedAccountIsUnauthorized() throws Exception {
        String email = "locked.user@gmail.com";
        String id = userId(login(token(GOOGLE_KEY, GOOGLE_ISSUER, WEB_CLIENT, "g-500", email, true, 600))
                .andExpect(status().isOk()));
        try (MongoClient client = MongoClients.create(MONGO_BASE)) {
            Object key = ObjectId.isValid(id) ? new ObjectId(id) : id;
            client.getDatabase(DB_NAME).getCollection("users")
                    .updateOne(new Document("_id", key), new Document("$set", new Document("status", "LOCKED")));
        }

        login(token(GOOGLE_KEY, GOOGLE_ISSUER, WEB_CLIENT, "g-500", email, true, 600))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("auth.account.locked"));
    }

    private ResultActions login(String idToken) throws Exception {
        return mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"idToken\":\"" + idToken + "\"}"));
    }

    private static String userId(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.data.user.id");
    }

    /** ID token theo định dạng của Google (RS256, kid), hết hạn sau {@code expiresInSeconds} (âm = đã hết hạn). */
    private static String token(RSAKey key, String issuer, String audience, String subject, String email,
                                boolean emailVerified, long expiresInSeconds) throws Exception {
        long now = System.currentTimeMillis();
        long exp = now + expiresInSeconds * 1000;
        // Như token thật của Google: hiệu lực 1 giờ, iat = exp - 1 giờ (token hết hạn vẫn có iat trước exp).
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .audience(audience)
                .subject(subject)
                .claim("email", email)
                .claim("email_verified", emailVerified)
                .claim("name", "Người dùng Google")
                .claim("picture", "https://lh3.googleusercontent.com/a/test")
                .issueTime(new Date(exp - 3_600_000))
                .expirationTime(new Date(exp))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID())
                .type(JOSEObjectType.JWT).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private static RSAKey rsaKey(String kid) {
        try {
            return new RSAKeyGenerator(2048).keyID(kid).generate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
