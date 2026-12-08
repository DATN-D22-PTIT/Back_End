package com.weather.service1;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.NotificationEvent;
import com.weather.service1.model.NotificationType;
import com.weather.service1.model.UserNotification;
import com.weather.service1.service.PushNotificationService;
import com.weather.service1.support.AbstractIntegrationTest;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thông báo đẩy qua FCM (stub OAuth2 + FCM của StubServer) với file khóa service account sinh ngẫu nhiên: JWT ký RS256 đúng,
 * broadcast tới thiết bị đã đăng ký, token UNREGISTERED bị xóa, nội dung dịch theo ngôn ngữ thiết bị.
 */
class PushNotificationTest extends AbstractIntegrationTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static PublicKey publicKey;
    private static final Path KEY_FILE = writeServiceAccount();

    @Autowired
    private PushNotificationService pushService;

    @DynamicPropertySource
    static void push(DynamicPropertyRegistry registry) {
        registry.add("app.notification.push.credentials-file", KEY_FILE::toString);
        registry.add("app.notification.push.send-url", () -> STUB.baseUrl() + "/fcm/v1/projects/{projectId}/messages:send");
    }

    private static Path writeServiceAccount() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();
            publicKey = pair.getPublic();
            String pem = "-----BEGIN PRIVATE KEY-----\n"
                    + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII)).encodeToString(pair.getPrivate().getEncoded())
                    + "\n-----END PRIVATE KEY-----\n";
            String json = JSON.writeValueAsString(Map.of("type", "service_account", "project_id", "wt-test",
                    "private_key_id", "k1", "private_key", pem, "client_email", "push@wt-test.iam.gserviceaccount.com",
                    "token_uri", STUB.baseUrl() + "/oauth2/token"));
            Path file = Files.createTempFile("wt-fcm-", ".json");
            Files.writeString(file, json);
            file.toFile().deleteOnExit();
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    @BeforeEach
    void clean() {
        mongo.getCollection("user_devices").deleteMany(new Document());
        STUB.fcmBodies.clear();
        STUB.fcmAuthorizations.clear();
    }

    private void register(String user, String token, String locale) throws Exception {
        mvc.perform(post("/api/v1/notifications/devices").header(AUTHORIZATION, bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\",\"platform\":\"ANDROID\",\"locale\":\"" + locale + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pushAvailable").value(true));
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (!condition.getAsBoolean()) {
            if (System.currentTimeMillis() > deadline) {
                throw new AssertionError("Hết thời gian chờ thông báo đẩy");
            }
            Thread.sleep(50);
        }
    }

    private static JsonNode message(String token) throws IOException {
        for (String body : STUB.fcmBodies) {
            JsonNode node = JSON.readTree(body).path("message");
            if (token.equals(node.path("token").asText())) {
                return node;
            }
        }
        throw new AssertionError("Không có thông báo cho token " + token);
    }

    @Test
    void broadcast_day_toi_thiet_bi_va_xoa_token_khong_con_hop_le() throws Exception {
        register("ps-u1", "good-tok-1", "vi");
        register("ps-u2", "bad-tok-1", "en");
        mvc.perform(post("/api/v1/notifications/broadcast").header(AUTHORIZATION, bearer("ps-admin", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Bảo trì\",\"content\":\"Hệ thống bảo trì lúc 23:00\",\"severity\":\"DANGER\","
                                + "\"link\":\"/notifications\"}"))
                .andExpect(status().isOk());
        await(() -> STUB.fcmBodies.size() >= 2);

        JsonNode good = message("good-tok-1");
        assertThat(good.path("notification").path("title").asText()).isEqualTo("Bảo trì");
        assertThat(good.path("notification").path("body").asText()).isEqualTo("Hệ thống bảo trì lúc 23:00");
        assertThat(good.path("data").path("type").asText()).isEqualTo("SYSTEM");
        assertThat(good.path("data").path("link").asText()).isEqualTo("/notifications");
        assertThat(good.path("data").path("eventId").asText()).isNotBlank();
        assertThat(good.path("android").path("priority").asText()).isEqualTo("HIGH");
        assertThat(STUB.fcmAuthorizations).allMatch("Bearer stub-access-token"::equals);

        // JWT gửi Google: ký RS256 bằng khóa của service account, đúng iss / aud / scope.
        assertThat(STUB.lastOauthForm.get("grant_type")).isEqualTo("urn:ietf:params:oauth:grant-type:jwt-bearer");
        Claims claims = Jwts.parserBuilder().setSigningKey(publicKey).build()
                .parseClaimsJws(STUB.lastOauthForm.get("assertion")).getBody();
        assertThat(claims.getIssuer()).isEqualTo("push@wt-test.iam.gserviceaccount.com");
        assertThat(claims.getAudience()).isEqualTo(STUB.baseUrl() + "/oauth2/token");
        assertThat(claims.get("scope", String.class)).isEqualTo("https://www.googleapis.com/auth/firebase.messaging");

        await(() -> mongo.getCollection("user_devices").countDocuments(new Document("token", "bad-tok-1")) == 0);
        assertThat(mongo.getCollection("user_devices").countDocuments(new Document("token", "good-tok-1"))).isEqualTo(1);
    }

    @Test
    void thong_bao_moi_dich_theo_ngon_ngu_thiet_bi_va_token_duoc_dung_lai() throws Exception {
        register("ps-u3", "good-tok-en", "en");
        register("ps-u3", "good-tok-vi", "vi");
        String eventId = new ObjectId().toHexString();
        NotificationEvent event = NotificationEvent.builder()
                .id(eventId)
                .type(NotificationType.RAIN_ALERT)
                .severity(AdvisoryLevel.INFO)
                .title("Mưa")
                .content("Mưa")
                .messageKey("notification.rain")
                .params(List.of("Hà Nội", "07:00-09:00", "12/11", 80.0, 3.5))
                .regionCode("01")
                .link("/forecast?region=01")
                .createdAt(Instant.now())
                .build();
        UserNotification created = UserNotification.builder().userId("ps-u3").eventId(eventId).type(NotificationType.RAIN_ALERT)
                .build();
        int oauthBefore = STUB.oauthCalls.get();
        pushService.pushCreated(List.of(created), Map.of(eventId, event));
        await(() -> STUB.fcmBodies.size() >= 2);

        assertThat(message("good-tok-en").path("notification").path("title").asText())
                .isEqualTo("Chance of rain during your commute in Hà Nội (07:00-09:00)");
        assertThat(message("good-tok-vi").path("notification").path("title").asText())
                .isEqualTo("Khả năng mưa giờ đi làm tại Hà Nội (07:00-09:00)");
        JsonNode en = message("good-tok-en");
        assertThat(en.path("data").path("regionCode").asText()).isEqualTo("01");
        assertThat(en.path("android").path("priority").asText()).isEqualTo("NORMAL");
        assertThat(STUB.oauthCalls.get() - oauthBefore).isLessThanOrEqualTo(1);   // access token được cache
    }
}
