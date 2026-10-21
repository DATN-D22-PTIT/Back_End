package com.weather.service1;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.security.config.JwtProperties;
import com.weather.security.jwt.JwtTokenProvider;
import com.weather.service1.support.AbstractIntegrationTest;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tùy chọn cá nhân UC6.4 (GET / PUT /api/v1/preferences): bắt buộc access token (401 / 403 hết hạn), cập nhật từng phần,
 * kiểm tra giá trị, vị trí mặc định tra trong danh mục tỉnh, không đụng tới trường khác của user_preferences.
 */
class PreferenceApiTest extends AbstractIntegrationTest {

    private static final String URL = "/api/v1/preferences";

    @Autowired
    private ObjectMapper objectMapper;

    @Value("${jwt.secret}")
    private String secret;

    @Test
    void requiresValidToken() throws Exception {
        mvc.perform(get(URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.unauthorized"));
        // Header định danh do client tự gửi bị bỏ qua.
        mvc.perform(get(URL).header("X-User-Id", "pref-hacker"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(URL).header(AUTHORIZATION, "Bearer khong-phai-jwt"))
                .andExpect(status().isUnauthorized());
        mvc.perform(json(put(URL), "{\"tempUnit\":\"F\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(URL).header(AUTHORIZATION, expiredBearer("pref-expired")).header("Accept-Language", "en"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("auth.token.expired"))
                .andExpect(jsonPath("$.message").value("Your session has expired, please refresh the token"));
    }

    @Test
    void newUserHasNullFieldsThenPartialUpdates() throws Exception {
        String user = "pref-u1";
        JsonNode empty = data(mvc.perform(get(URL).header(AUTHORIZATION, bearer(user))).andExpect(status().isOk()));
        for (String field : List.of("defaultRegion", "tempUnit", "windUnit", "language", "themeMode", "updatedAt")) {
            assertThat(empty.has(field)).as(field).isTrue();
            assertThat(empty.get(field).isNull()).as(field).isTrue();
        }

        JsonNode first = data(mvc.perform(json(put(URL), "{\"tempUnit\":\"F\"}").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk()));
        assertThat(first.get("tempUnit").asText()).isEqualTo("F");
        assertThat(first.get("windUnit").isNull()).isTrue();
        assertThat(first.get("defaultRegion").isNull()).isTrue();
        assertThat(first.get("updatedAt").asText()).endsWith("Z");

        JsonNode second = data(mvc.perform(json(put(URL),
                        "{\"defaultRegionCode\":\" 79 \",\"windUnit\":\"ms\",\"language\":\"en\",\"themeMode\":\"dark\",\"tempUnit\":null}")
                        .header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk()));
        assertThat(second.get("tempUnit").asText()).isEqualTo("F");
        assertThat(second.get("windUnit").asText()).isEqualTo("ms");
        assertThat(second.get("language").asText()).isEqualTo("en");
        assertThat(second.get("themeMode").asText()).isEqualTo("dark");
        JsonNode region = second.get("defaultRegion");
        assertThat(region.get("code").asText()).isEqualTo("79");
        assertThat(region.get("name").asText()).contains("Hồ Chí Minh");
        assertThat(region.get("lat").asDouble()).isBetween(8.0, 12.0);
        assertThat(region.get("lon").asDouble()).isBetween(105.0, 108.0);

        JsonNode again = data(mvc.perform(get(URL).header(AUTHORIZATION, bearer(user))).andExpect(status().isOk()));
        assertThat(again).isEqualTo(second);
        Document stored = mongo.getCollection("user_preferences").find(new Document("_id", user)).first();
        assertThat(stored).isNotNull();
        assertThat(stored.getString("defaultRegionCode")).isEqualTo("79");
        assertThat(stored).doesNotContainKey("_class");
    }

    @Test
    void invalidValuesAreRejected() throws Exception {
        String user = "pref-u2";
        record Case(String body, String code) {
        }
        for (Case c : List.of(
                new Case("{\"tempUnit\":\"K\"}", "preferences.tempUnit.invalid"),
                new Case("{\"tempUnit\":\"c\"}", "preferences.tempUnit.invalid"),
                new Case("{\"windUnit\":\"mph\"}", "preferences.windUnit.invalid"),
                new Case("{\"language\":\"fr\"}", "preferences.language.invalid"),
                new Case("{\"themeMode\":\"system\"}", "preferences.themeMode.invalid"),
                new Case("{\"defaultRegionCode\":\"99\"}", "preferences.defaultRegion.invalid"),
                new Case("{\"defaultRegionCode\":\"00070\"}", "preferences.defaultRegion.invalid"),
                new Case("{}", "preferences.empty"),
                new Case("{\"tempUnit\":\" \",\"language\":null}", "preferences.empty"))) {
            mvc.perform(json(put(URL), c.body()).header(AUTHORIZATION, bearer(user)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(c.code()));
        }
        mvc.perform(json(put(URL), "{\"windUnit\":\"mph\"}").header(AUTHORIZATION, bearer(user)).header("Accept-Language", "en"))
                .andExpect(jsonPath("$.message").value("Invalid wind unit \"mph\" (only kmh or ms)"));
        mvc.perform(json(put(URL), "{\"windUnit\":\"mph\"}").header(AUTHORIZATION, bearer(user)))
                .andExpect(jsonPath("$.message").value("Đơn vị gió \"mph\" không hợp lệ (chỉ nhận kmh hoặc ms)"));
        // Không tạo bản ghi khi request lỗi.
        assertThat(mongo.getCollection("user_preferences").countDocuments(new Document("_id", user))).isZero();
    }

    @Test
    void otherPreferenceFieldsAreUntouched() throws Exception {
        String user = "pref-u3";
        mongo.getCollection("user_preferences").insertOne(new Document("_id", user)
                .append("watchedRegionCodes", List.of("01", "48"))
                .append("commuteWindows", List.of(new Document("start", "07:00").append("end", "08:30")))
                .append("notifications", new Document("enabled", false).append("scope", "DEFAULT")));
        mvc.perform(json(put(URL), "{\"defaultRegionCode\":\"48\",\"themeMode\":\"light\"}").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultRegion.code").value("48"))
                .andExpect(jsonPath("$.data.themeMode").value("light"));
        Document stored = mongo.getCollection("user_preferences").find(new Document("_id", user)).first();
        assertThat(stored.getList("watchedRegionCodes", String.class)).containsExactly("01", "48");
        assertThat(stored.getList("commuteWindows", Document.class)).hasSize(1);
        assertThat(stored.get("notifications", Document.class).getBoolean("enabled")).isFalse();
        // Cài đặt thông báo dùng chung vị trí mặc định.
        mvc.perform(get("/api/v1/notifications/settings").header(AUTHORIZATION, bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultRegionCode").value("48"));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private JsonNode data(ResultActions actions) throws Exception {
        String body = actions.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(body).get("data");
    }

    /** Token đúng chữ ký nhưng đã hết hạn 60 giây trước. */
    private String expiredBearer(String userId) {
        JwtProperties props = new JwtProperties();
        props.setSecret(secret);
        props.setAccessTokenExpiration(-60);
        return "Bearer " + new JwtTokenProvider(props).generateAccessToken(userId, userId + "@example.com", userId,
                List.of("USER"));
    }
}
