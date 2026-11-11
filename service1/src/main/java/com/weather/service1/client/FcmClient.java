package com.weather.service1.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.model.PushMessage;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Client Firebase Cloud Messaging HTTP v1 (gửi thông báo đẩy tới một thiết bị). Xác thực bằng file khóa service account
 * (app.notification.push.credentials-file): ký JWT RS256 (iss = client_email, scope firebase.messaging, aud = token_uri), đổi
 * lấy access token OAuth2 của Google (cache tới gần hết hạn), rồi {@code POST messages:send}. Không ném lỗi: trả
 * {@link Result#INVALID_TOKEN} khi FCM báo token không còn dùng được (UNREGISTERED, sai định dạng, khác dự án) để xóa
 * thiết bị, {@link Result#FAILED} cho lỗi khác (chỉ ghi log).
 */
@Slf4j
@Component
public class FcmClient {

    static final String SCOPE = "https://www.googleapis.com/auth/firebase.messaging";
    private static final String GRANT_TYPE = "urn:ietf:params:oauth:grant-type:jwt-bearer";
    private static final Duration TOKEN_LIFETIME = Duration.ofHours(1);
    /** Lấy token mới trước khi token cũ hết hạn chừng này. */
    private static final Duration TOKEN_SKEW = Duration.ofMinutes(2);

    public enum Result { SENT, INVALID_TOKEN, FAILED }

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.PushProps props;
    private final Object tokenLock = new Object();
    /** null = chưa đọc file khóa; Optional.empty() = đọc lỗi (không thử lại tới khi khởi động lại). */
    private volatile Optional<ServiceAccount> account;
    private String accessToken;
    private Instant accessTokenExpiresAt = Instant.EPOCH;

    public FcmClient(@Qualifier("fcmRestClient") RestClient http, ObjectMapper mapper, AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.props = props.getNotification().getPush();
    }

    /** true khi đã bật và đọc được file khóa service account. */
    public boolean available() {
        return props.isEnabled() && props.getCredentialsFile() != null && !props.getCredentialsFile().isBlank()
                && account().isPresent();
    }

    public Result send(PushMessage message) {
        Optional<ServiceAccount> sa = account();
        if (!props.isEnabled() || sa.isEmpty()) {
            return Result.FAILED;
        }
        String body;
        try {
            body = mapper.writeValueAsString(Map.of("message", payload(message)));
        } catch (JsonProcessingException e) {
            log.warn("Không dựng được thông báo FCM: {}", e.getMessage());
            return Result.FAILED;
        }
        String url = props.getSendUrl().replace("{projectId}", sa.get().projectId());
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                http.post().uri(url)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken(sa.get(), attempt > 0))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .toBodilessEntity();
                return Result.SENT;
            } catch (HttpStatusCodeException e) {
                int status = e.getStatusCode().value();
                if (status == 401 && attempt == 0) {
                    continue;                                   // access token bị thu hồi / hết hạn sớm: lấy lại một lần
                }
                if (invalidToken(status, e.getResponseBodyAsString())) {
                    return Result.INVALID_TOKEN;
                }
                log.warn("FCM từ chối thông báo ({}): {}", status, abbreviate(e.getResponseBodyAsString()));
                return Result.FAILED;
            } catch (RestClientException | IllegalStateException e) {
                log.warn("Gửi FCM lỗi: {}", e.getMessage());
                return Result.FAILED;
            }
        }
        return Result.FAILED;
    }

    private Map<String, Object> payload(PushMessage m) {
        Map<String, Object> msg = new LinkedHashMap<>();
        msg.put("token", m.token());
        msg.put("notification", Map.of("title", nullToEmpty(m.title()), "body", nullToEmpty(m.body())));
        msg.put("data", m.data() == null ? Map.of() : m.data());
        Map<String, Object> androidNotification = new LinkedHashMap<>();
        if (props.getAndroidChannelId() != null && !props.getAndroidChannelId().isBlank()) {
            androidNotification.put("channel_id", props.getAndroidChannelId());
        }
        androidNotification.put("default_sound", true);
        msg.put("android", Map.of("priority", m.highPriority() ? "HIGH" : "NORMAL", "notification", androidNotification));
        msg.put("apns", Map.of("headers", Map.of("apns-priority", m.highPriority() ? "10" : "5"),
                "payload", Map.of("aps", Map.of("sound", "default"))));
        return msg;
    }

    /** UNREGISTERED (404), token sai định dạng (400 nói về registration token), SENDER_ID_MISMATCH (403). */
    static boolean invalidToken(int status, String body) {
        String text = body == null ? "" : body;
        return status == 404 || text.contains("UNREGISTERED") || text.contains("SENDER_ID_MISMATCH")
                || (status == 400 && text.toLowerCase().contains("registration token"));
    }

    private String accessToken(ServiceAccount sa, boolean forceRefresh) {
        synchronized (tokenLock) {
            Instant now = Instant.now();
            if (!forceRefresh && accessToken != null && now.isBefore(accessTokenExpiresAt.minus(TOKEN_SKEW))) {
                return accessToken;
            }
            String assertion = Jwts.builder()
                    .setHeaderParam("kid", sa.privateKeyId())
                    .setIssuer(sa.clientEmail())
                    .setAudience(sa.tokenUri())
                    .claim("scope", SCOPE)
                    .setIssuedAt(Date.from(now))
                    .setExpiration(Date.from(now.plus(TOKEN_LIFETIME)))
                    .signWith(sa.privateKey(), SignatureAlgorithm.RS256)
                    .compact();
            MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
            form.add("grant_type", GRANT_TYPE);
            form.add("assertion", assertion);
            String response = http.post().uri(sa.tokenUri())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(String.class);
            try {
                JsonNode json = mapper.readTree(response);
                String token = json.path("access_token").asText(null);
                if (token == null || token.isBlank()) {
                    throw new IllegalStateException("Google không trả access_token");
                }
                accessToken = token;
                accessTokenExpiresAt = now.plusSeconds(json.path("expires_in").asLong(TOKEN_LIFETIME.toSeconds()));
                return token;
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Phản hồi access token không hợp lệ", e);
            }
        }
    }

    private Optional<ServiceAccount> account() {
        Optional<ServiceAccount> current = account;
        if (current != null) {
            return current;
        }
        synchronized (tokenLock) {
            if (account == null) {
                account = load();
            }
            return account;
        }
    }

    private Optional<ServiceAccount> load() {
        String file = props.getCredentialsFile();
        if (file == null || file.isBlank()) {
            return Optional.empty();
        }
        try {
            JsonNode json = mapper.readTree(Files.readString(Path.of(file)));
            String projectId = props.getProjectId() == null || props.getProjectId().isBlank()
                    ? json.path("project_id").asText("") : props.getProjectId();
            ServiceAccount sa = new ServiceAccount(projectId, json.path("client_email").asText(""),
                    json.path("private_key_id").asText(""), parsePrivateKey(json.path("private_key").asText("")),
                    json.path("token_uri").asText("https://oauth2.googleapis.com/token"));
            if (sa.projectId().isBlank() || sa.clientEmail().isBlank()) {
                log.warn("File khóa Firebase thiếu project_id / client_email: tắt thông báo đẩy");
                return Optional.empty();
            }
            log.info("Thông báo đẩy FCM: dự án {}", sa.projectId());
            return Optional.of(sa);
        } catch (IOException | GeneralSecurityException | IllegalArgumentException e) {
            log.warn("Không đọc được file khóa Firebase ({}): tắt thông báo đẩy", e.getMessage());
            return Optional.empty();
        }
    }

    static PrivateKey parsePrivateKey(String pem) throws GeneralSecurityException {
        String base64 = pem.replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        if (base64.isEmpty()) {
            throw new GeneralSecurityException("thiếu private_key");
        }
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
    }

    private static String nullToEmpty(String s) {
        return s == null ? "" : s;
    }

    private static String abbreviate(String s) {
        return s == null || s.length() <= 300 ? s : s.substring(0, 300) + "...";
    }

    private record ServiceAccount(String projectId, String clientEmail, String privateKeyId, PrivateKey privateKey,
                                  String tokenUri) {
    }
}
