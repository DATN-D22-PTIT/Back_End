package com.weather.service1;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.ValidationAction;
import com.mongodb.client.model.ValidationLevel;
import com.mongodb.client.model.ValidationOptions;
import com.weather.service1.cache.GeoCache;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.AdvisorySnapshot;
import com.weather.service1.model.AdvisoryType;
import com.weather.service1.model.ForecastMetrics;
import com.weather.service1.model.ForecastPoint;
import com.weather.service1.model.ForecastSeries;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.service.NotificationDispatchService;
import com.weather.service1.support.AbstractIntegrationTest;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thông báo: cài đặt, sinh thông báo từ cảnh báo / mưa giờ đi làm / bản tin sáng (chống trùng, phạm vi, minLevel, giờ yên lặng,
 * tắt tổng / tắt loại), API đọc / đánh dấu / xóa, thông báo hệ thống (403 / ok + nhận lười). Cảnh báo được đặt thẳng vào cache
 * advisories ("snapshot:all"), chuỗi dự báo của Cần Thơ (92) vào "series:92" (giá trị lành: không tạo cảnh báo cho test khác dùng
 * chung DB / cache). Collection thông báo + user_preferences của DB thử được gắn validator của database/mongodb/02_init_weather_db.js.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class NotificationApiTest extends AbstractIntegrationTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter TIME_LABEL = DateTimeFormatter.ofPattern("HH:mm dd/MM");
    /** Tỉnh: A Hà Nội, B TP. Hồ Chí Minh, C Đà Nẵng, D Khánh Hòa, H Cần Thơ (vị trí mặc định có chuỗi dự báo). */
    private static final String A = "01";
    private static final String B = "79";
    private static final String C = "48";
    private static final String D = "56";
    private static final String H = "92";
    private static final String U1 = "nb-u1";
    private static final String U2 = "nb-u2";
    private static final String U3 = "nb-u3";
    private static final String U4 = "nb-u4";
    private static final String U5 = "nb-u5";
    private static final String U6 = "nb-u6";
    private static final String U7 = "nb-u7";
    private static final String U8 = "nb-u8";
    private static final String U9 = "nb-u9";
    private static final String ADMIN = "nb-admin";

    private static final String NOTIFY_TYPES = "[\"SEVERE_WEATHER\", \"RAIN_ALERT\", \"TEMPERATURE_ALERT\", \"DAILY_SUMMARY\", "
            + "\"SIMULATION\", \"SYSTEM\"]";
    private static final String HHMM = "{\"bsonType\": \"string\", \"pattern\": \"^([01][0-9]|2[0-3]):[0-5][0-9]$\"}";
    private static final String STR_N = "{\"bsonType\": [\"string\", \"null\"]}";
    private static final String DATE_N = "{\"bsonType\": [\"date\", \"null\"]}";

    /** Bản sao validator user_preferences của 02_init_weather_db.js (kèm notifications). */
    private static final String PREFS_VALIDATOR = """
            {"$jsonSchema": {"bsonType": "object", "properties": {
              "_id": {"bsonType": ["string", "objectId"]},
              "defaultRegionCode": %s,
              "watchedRegionCodes": {"bsonType": "array", "items": {"bsonType": "string"}},
              "commuteWindows": {"bsonType": "array", "items": {"bsonType": "object", "required": ["start", "end"],
                "properties": {"start": %s, "end": %s}}},
              "notifications": {"bsonType": "object", "properties": {
                "enabled": {"bsonType": "bool"},
                "scope": {"bsonType": "string", "enum": ["FAVORITES", "DEFAULT"]},
                "minLevel": {"bsonType": "string", "enum": ["INFO", "WARNING", "DANGER"]},
                "quietHours": {"bsonType": "object", "required": ["enabled", "start", "end"],
                  "properties": {"enabled": {"bsonType": "bool"}, "start": %s, "end": %s}},
                "createdAt": {"bsonType": "date"}, "updatedAt": {"bsonType": "date"}}},
              "updatedAt": {"bsonType": "date"}}}}""".formatted(STR_N, HHMM, HHMM, HHMM, HHMM);

    /** Bản sao validator notification_events của 02_init_weather_db.js. */
    private static final String EVENTS_VALIDATOR = """
            {"$jsonSchema": {"bsonType": "object", "required": ["type", "severity", "title", "createdAt"], "properties": {
              "type": {"bsonType": "string", "enum": %s},
              "severity": {"bsonType": "string", "enum": ["INFO", "WARNING", "DANGER"]},
              "title": {"bsonType": "string", "minLength": 1},
              "content": %s, "messageKey": %s, "params": {"bsonType": ["array", "null"]}, "regionCode": %s,
              "audience": {"bsonType": ["string", "null"], "enum": ["ALL", "REGION", null]},
              "link": %s, "dedupeKey": %s, "createdBy": %s, "relatedEntity": %s,
              "relatedId": {"bsonType": ["string", "objectId", "null"]},
              "createdAt": {"bsonType": "date"}, "expiresAt": %s}}}"""
            .formatted(NOTIFY_TYPES, STR_N, STR_N, STR_N, STR_N, STR_N, STR_N, STR_N, DATE_N);

    /** Bản sao validator user_notifications của 02_init_weather_db.js. */
    private static final String USER_NOTIFICATIONS_VALIDATOR = """
            {"$jsonSchema": {"bsonType": "object", "required": ["userId", "eventId", "isRead"], "properties": {
              "userId": {"bsonType": "string"},
              "eventId": {"bsonType": ["objectId", "string"]},
              "channel": {"bsonType": ["string", "null"], "enum": ["IN_APP", "EMAIL", "SMS", "PUSH", null]},
              "type": {"bsonType": ["string", "null"], "enum": %s},
              "isRead": {"bsonType": "bool"}, "deleted": {"bsonType": "bool"},
              "deliveredAt": {"bsonType": "date"}, "readAt": %s, "eventCreatedAt": %s, "expiresAt": %s}}}"""
            .formatted(NOTIFY_TYPES.replace("]", ", null]"), DATE_N, DATE_N, DATE_N);

    /** Bản sao validator notification_settings của 02_init_weather_db.js. */
    private static final String SETTINGS_VALIDATOR = """
            {"$jsonSchema": {"bsonType": "object", "required": ["userId", "notificationType", "channel", "enabled"],
              "properties": {
              "userId": {"bsonType": "string"},
              "notificationType": {"bsonType": "string", "enum": %s},
              "channel": {"bsonType": "string", "enum": ["IN_APP", "EMAIL", "SMS", "PUSH"]},
              "enabled": {"bsonType": "bool"}, "regionCode": %s,
              "threshold": {"bsonType": ["object", "null"]}, "updatedAt": {"bsonType": "date"}}}}"""
            .formatted(NOTIFY_TYPES, STR_N);

    /** Mốc dùng chung giữa các bước (JUnit tạo instance mới cho mỗi test). */
    private static Instant now;
    private static Map<String, List<Advisory>> baseline;
    private static String windowStart;
    private static String windowEnd;
    private static LocalDate windowDate;

    @Autowired
    NotificationDispatchService dispatch;
    @Autowired
    AdvisoryService advisoryService;
    @Autowired
    GeoCache cache;
    @Autowired
    UnitCatalog catalog;
    @Autowired
    ObjectMapper json;

    // ---------------------------------------------------------------- đăng nhập, cài đặt

    @Test
    @Order(1)
    void everyEndpointRequiresLogin() throws Exception {
        applyValidator("user_preferences", PREFS_VALIDATOR);
        applyValidator("notification_events", EVENTS_VALIDATOR);
        applyValidator("user_notifications", USER_NOTIFICATIONS_VALIDATOR);
        applyValidator("notification_settings", SETTINGS_VALIDATOR);
        for (MockHttpServletRequestBuilder r : List.of(get("/api/v1/notifications"), get("/api/v1/notifications/unread-count"),
                post("/api/v1/notifications/" + new ObjectId() + "/read"), post("/api/v1/notifications/read-all"),
                delete("/api/v1/notifications/" + new ObjectId()), get("/api/v1/notifications/settings"),
                get("/api/v1/notifications/broadcasts").header("X-User-Roles", "ADMIN"))) {
            mvc.perform(r)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("error.unauthorized"))
                    .andExpect(jsonPath("$.message").value("Bạn chưa đăng nhập hoặc phiên đăng nhập đã hết hạn"));
        }
        mvc.perform(json(put("/api/v1/notifications/settings"), settings(true, Map.of(), "FAVORITES", "WARNING", false, "22:00", "06:00")))
                .andExpect(status().isUnauthorized());
        mvc.perform(json(post("/api/v1/notifications/broadcast"), broadcast("T", "C", "INFO", null, null))
                        .header("X-User-Id", " ").header("X-User-Roles", "ADMIN").header("Accept-Language", "en"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("You are not signed in or your session has expired"));
    }

    @Test
    @Order(2)
    void settingsDefaultsValidationAndStorage() throws Exception {
        mvc.perform(get("/api/v1/notifications/settings").header(AUTHORIZATION, bearer(U8)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.types.SEVERE_WEATHER").value(true))
                .andExpect(jsonPath("$.data.types.TEMPERATURE_ALERT").value(true))
                .andExpect(jsonPath("$.data.types.RAIN_ALERT").value(true))
                .andExpect(jsonPath("$.data.types.DAILY_SUMMARY").value(false))
                .andExpect(jsonPath("$.data.types.SYSTEM").value(true))
                .andExpect(jsonPath("$.data.types.SIMULATION").doesNotExist())
                .andExpect(jsonPath("$.data.scope").value("FAVORITES"))
                .andExpect(jsonPath("$.data.minLevel").value("WARNING"))
                .andExpect(jsonPath("$.data.quietHours.enabled").value(false))
                .andExpect(jsonPath("$.data.quietHours.start").value("22:00"))
                .andExpect(jsonPath("$.data.quietHours.end").value("06:00"))
                .andExpect(jsonPath("$.data.defaultRegionCode").doesNotExist());
        assertThat(mongo.getCollection("user_preferences").countDocuments(new Document("_id", U8))).as("GET không ghi").isZero();
        for (String bad : List.of("99", "00070", "Hà Nội")) {
            mvc.perform(json(put("/api/v1/notifications/settings"), settings(true, Map.of(), "DEFAULT", "INFO", false, "22:00", "06:00",
                            bad)).header(AUTHORIZATION, bearer(U8)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("notification.settings.defaultRegion.invalid"))
                    .andExpect(jsonPath("$.message").value("Vị trí mặc định không hợp lệ (cần mã tỉnh/thành phố): " + bad));
        }
        mvc.perform(json(put("/api/v1/notifications/settings"), settings(true, Map.of(), "DEFAULT", "INFO", false, "22:00", "06:00",
                        "99")).header(AUTHORIZATION, bearer(U8)).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Invalid default location (a province/city code is required): 99"));

        mvc.perform(json(put("/api/v1/notifications/settings"), settings(true, Map.of(), "ALL", "WARNING", false, "22:00", "06:00"))
                        .header(AUTHORIZATION, bearer(U8)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors.scope").value("scope chỉ nhận FAVORITES hoặc DEFAULT"));
        mvc.perform(json(put("/api/v1/notifications/settings"), settings(true, Map.of(), "DEFAULT", "HIGH", true, "7:00", "06:00"))
                        .header(AUTHORIZATION, bearer(U8)).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.minLevel").value("minLevel must be INFO, WARNING or DANGER"))
                .andExpect(jsonPath("$.errors['quietHours.start']").value("Quiet hours must be formatted HH:mm (00:00 to 23:59)"));
        mvc.perform(json(put("/api/v1/notifications/settings"), "{\"enabled\":true}").header(AUTHORIZATION, bearer(U8)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.types").value("Cần danh sách loại thông báo (types)"))
                .andExpect(jsonPath("$.errors.quietHours").exists());
        mvc.perform(json(put("/api/v1/notifications/settings"), settings(true, Map.of(), "DEFAULT", "INFO", true, "22:00", "22:00"))
                        .header(AUTHORIZATION, bearer(U8)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("notification.settings.quietHours.invalid"))
                .andExpect(jsonPath("$.message").value("Giờ bắt đầu và kết thúc của giờ yên lặng phải khác nhau"));
        for (String bad : List.of("FOO", "SIMULATION")) {
            mvc.perform(json(put("/api/v1/notifications/settings"), settings(true, Map.of(bad, true), "DEFAULT", "INFO", false,
                            "22:00", "06:00")).header(AUTHORIZATION, bearer(U8)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("notification.settings.type.invalid"))
                    .andExpect(jsonPath("$.message").value("Loại thông báo không hợp lệ hoặc thiếu giá trị: " + bad));
        }
        assertThat(mongo.getCollection("user_preferences").countDocuments(new Document("_id", U8))).isZero();

        // Lưu lần đầu: loại không gửi giữ mặc định; start = end khi giờ yên lặng tắt vẫn hợp lệ.
        mvc.perform(json(put("/api/v1/notifications/settings"), settings(true, Map.of("DAILY_SUMMARY", true, "RAIN_ALERT", false),
                        "DEFAULT", "DANGER", false, "23:00", "23:00", " 92 ")).header(AUTHORIZATION, bearer(U8)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultRegionCode").value("92"))
                .andExpect(jsonPath("$.data.types.DAILY_SUMMARY").value(true))
                .andExpect(jsonPath("$.data.types.RAIN_ALERT").value(false))
                .andExpect(jsonPath("$.data.types.SEVERE_WEATHER").value(true))
                .andExpect(jsonPath("$.data.scope").value("DEFAULT"))
                .andExpect(jsonPath("$.data.minLevel").value("DANGER"))
                .andExpect(jsonPath("$.data.quietHours.start").value("23:00"));
        Document pref = mongo.getCollection("user_preferences").find(new Document("_id", U8)).first();
        Document n = pref.get("notifications", Document.class);
        assertThat(pref).doesNotContainKeys("_class", "watchedRegionCodes");
        assertThat(pref.getString("defaultRegionCode")).isEqualTo("92");
        mvc.perform(get("/api/v1/notifications/settings").header(AUTHORIZATION, bearer(U8)))
                .andExpect(jsonPath("$.data.defaultRegionCode").value("92"))
                .andExpect(jsonPath("$.data.scope").value("DEFAULT"));
        assertThat(n.getBoolean("enabled")).isTrue();
        assertThat(n.getString("scope")).isEqualTo("DEFAULT");
        assertThat(n.getString("minLevel")).isEqualTo("DANGER");
        assertThat(n.get("quietHours", Document.class)).isEqualTo(new Document("enabled", false).append("start", "23:00")
                .append("end", "23:00"));
        Date createdAt = n.getDate("createdAt");
        List<Document> rows = mongo.getCollection("notification_settings").find(new Document("userId", U8)).into(new ArrayList<>());
        assertThat(rows).hasSize(5);
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.getString("channel")).isEqualTo("IN_APP");
            assertThat(r.containsKey("regionCode")).isTrue();
            assertThat(r.get("regionCode")).isNull();
            assertThat(r).doesNotContainKey("_class");
        });
        assertThat(rows.stream().filter(r -> r.getBoolean("enabled")).map(r -> r.getString("notificationType")).toList())
                .containsExactlyInAnyOrder("SEVERE_WEATHER", "TEMPERATURE_ALERT", "DAILY_SUMMARY", "SYSTEM");

        // Lưu lại: createdAt giữ nguyên, loại đã lưu không gửi giữ nguyên, không thêm dòng.
        mvc.perform(json(put("/api/v1/notifications/settings"), settings(false, Map.of("SYSTEM", false), "FAVORITES", "INFO", true,
                        "22:30", "05:45")).header(AUTHORIZATION, bearer(U8)).header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.types.DAILY_SUMMARY").value(true))
                .andExpect(jsonPath("$.data.types.RAIN_ALERT").value(false))
                .andExpect(jsonPath("$.data.types.SYSTEM").value(false))
                .andExpect(jsonPath("$.data.quietHours.enabled").value(true))
                .andExpect(jsonPath("$.data.quietHours.end").value("05:45"))
                .andExpect(jsonPath("$.data.defaultRegionCode").doesNotExist());
        Document saved = mongo.getCollection("user_preferences").find(new Document("_id", U8)).first();
        Document again = saved.get("notifications", Document.class);
        assertThat(again.getDate("createdAt")).isEqualTo(createdAt);
        // defaultRegionCode null = bỏ chọn vị trí mặc định.
        assertThat(saved.containsKey("defaultRegionCode")).isTrue();
        assertThat(saved.get("defaultRegionCode")).isNull();
        assertThat(mongo.getCollection("notification_settings").countDocuments(new Document("userId", U8))).isEqualTo(5);
        // U8 trở lại mặc định cho bước thông báo hệ thống (người dùng chưa lưu cài đặt).
        mongo.getCollection("user_preferences").deleteOne(new Document("_id", U8));
        mongo.getCollection("notification_settings").deleteMany(new Document("userId", U8));
    }

    // ---------------------------------------------------------------- sinh thông báo từ cảnh báo

    @Test
    @Order(3)
    void dispatchAdvisoriesHonoursScopeLevelsQuietHoursAndToggles() throws Exception {
        now = Instant.now().truncatedTo(ChronoUnit.MINUTES);
        baseline = new LinkedHashMap<>();
        baseline.put(A, List.of(adv(AdvisoryType.HEAT_EXTREME, AdvisoryLevel.DANGER, 2, 6, 39.5, "°C"),
                adv(AdvisoryType.HUMID, AdvisoryLevel.INFO, 1, 4, 95, "%")));
        baseline.put(B, List.of(adv(AdvisoryType.STRONG_WIND, AdvisoryLevel.WARNING, 3, 5, 55, "km/h"),
                adv(AdvisoryType.FOG, AdvisoryLevel.INFO, 1, 2, 800, "m")));
        baseline.put(H, List.of(adv(AdvisoryType.HEAVY_RAIN, AdvisoryLevel.WARNING, 1, 10, 63, "mm")));
        baseline.put(D, List.of(adv(AdvisoryType.THUNDERSTORM, AdvisoryLevel.DANGER, 4, 8, 3200, "J/kg")));
        // Lũ bắt đầu sau app.notification.advisory-lead (48 giờ): chưa báo.
        baseline.put(C, List.of(adv(AdvisoryType.FLOOD, AdvisoryLevel.WARNING, 60, 84, 900, "m³/s")));
        putSnapshot(baseline);

        // U1: mặc định (FAVORITES, WARNING), vị trí mặc định H, yêu thích A, B, C.
        prefs(U1, H, List.of(A, B, C));
        // U2: chỉ có vị trí gần nhất (user_location_contexts), không có user_preferences.
        location(U2, D);
        // U3: vị trí mặc định H chọn qua cài đặt (ưu tiên hơn vị trí gần nhất D), scope DEFAULT (chỉ H), minLevel INFO, tắt mưa
        // giờ đi làm.
        prefs(U3, null, List.of(A, B));
        location(U3, D);
        saveSettings(U3, settings(true, Map.of("RAIN_ALERT", false), "DEFAULT", "INFO", false, "22:00", "06:00", H));
        // U4: vị trí mặc định A, minLevel INFO -> nhận cả sương mù (INFO).
        prefs(U4, null, List.of(B));
        saveSettings(U4, settings(true, Map.of(), "FAVORITES", "INFO", false, "22:00", "06:00", A));
        // U9: chưa chọn vị trí mặc định -> vị trí gần nhất D (trước tỉnh yêu thích đầu tiên B); scope DEFAULT.
        prefs(U9, null, List.of(B));
        location(U9, D);
        saveSettings(U9, settings(true, Map.of(), "DEFAULT", "WARNING", false, "22:00", "06:00"));
        // U5: tắt tổng.
        prefs(U5, null, List.of(A, B));
        saveSettings(U5, settings(false, Map.of(), "FAVORITES", "WARNING", false, "22:00", "06:00"));
        // U6: tắt nắng nóng / rét.
        prefs(U6, null, List.of(A, B));
        saveSettings(U6, settings(true, Map.of("TEMPERATURE_ALERT", false), "FAVORITES", "WARNING", false, "22:00", "06:00"));
        // U7: đang trong giờ yên lặng -> chỉ DANGER.
        prefs(U7, null, List.of(A, B));
        LocalTime local = LocalTime.now(VN);
        saveSettings(U7, settings(true, Map.of(), "FAVORITES", "WARNING", true, local.minusHours(1).format(HH_MM),
                local.plusHours(1).format(HH_MM)));

        int created = dispatch.dispatchAdvisories();
        String heatA = advisoryKey(AdvisoryType.HEAT_EXTREME, A, baseline.get(A).get(0));
        String windB = advisoryKey(AdvisoryType.STRONG_WIND, B, baseline.get(B).get(0));
        String fogB = advisoryKey(AdvisoryType.FOG, B, baseline.get(B).get(1));
        String rainH = advisoryKey(AdvisoryType.HEAVY_RAIN, H, baseline.get(H).get(0));
        String thunderD = advisoryKey(AdvisoryType.THUNDERSTORM, D, baseline.get(D).get(0));
        assertThat(keys(U1)).containsExactlyInAnyOrder(heatA, windB, rainH);
        assertThat(keys(U2)).containsExactly(thunderD);
        assertThat(keys(U3)).containsExactly(rainH);
        assertThat(keys(U4)).containsExactlyInAnyOrder(heatA, windB, fogB);
        assertThat(keys(U5)).isEmpty();
        assertThat(keys(U6)).containsExactly(windB);
        assertThat(keys(U7)).containsExactly(heatA);
        assertThat(keys(U9)).containsExactly(thunderD);
        assertThat(created).isGreaterThanOrEqualTo(11);
        assertThat(mongo.getCollection("notification_events").countDocuments(new Document("dedupeKey",
                new Document("$regex", "^ADVISORY:(HUMID|FLOOD)")))).isZero();

        // Sự kiện: khóa chống trùng, bản tiếng Việt, messageKey + params, audience, link, hạn = to + 7 ngày.
        Document heat = event(heatA);
        Advisory a = baseline.get(A).get(0);
        assertThat(heat.getString("type")).isEqualTo("TEMPERATURE_ALERT");
        assertThat(heat.getString("severity")).isEqualTo("DANGER");
        assertThat(heat.getString("title")).isEqualTo(name(A) + ": Nắng nóng đặc biệt gay gắt, cao nhất 39,5°C");
        assertThat(heat.getString("content")).isEqualTo("Nắng nóng đặc biệt gay gắt, cao nhất 39,5°C tại " + name(A) + ", từ "
                + label(a.from()) + " đến " + label(a.to()) + ". Theo dõi dự báo và chủ động phòng tránh.");
        assertThat(heat.getString("messageKey")).isEqualTo("notification.advisory");
        assertThat(heat.getList("params", Object.class)).hasSize(4);
        assertThat(heat.getString("regionCode")).isEqualTo(A);
        assertThat(heat.getString("audience")).isEqualTo("REGION");
        assertThat(heat.getString("link")).isEqualTo("/forecast?region=01");
        assertThat(heat.getDate("expiresAt").toInstant()).isEqualTo(a.to().plus(Duration.ofDays(7)));
        assertThat(heat).doesNotContainKey("_class");
        assertThat(event(windB).getString("type")).isEqualTo("SEVERE_WEATHER");
        Document un = mongo.getCollection("user_notifications").find(new Document("userId", U1)
                .append("eventId", heat.getObjectId("_id"))).first();
        assertThat(un.get("eventId")).isInstanceOf(ObjectId.class);
        assertThat(un.getBoolean("isRead")).isFalse();
        assertThat(un.getBoolean("deleted")).isFalse();
        assertThat(un.getString("type")).isEqualTo("TEMPERATURE_ALERT");
        assertThat(un.getString("channel")).isEqualTo("IN_APP");
        assertThat(un.getDate("expiresAt")).isEqualTo(heat.getDate("expiresAt"));
        assertThat(un.getDate("eventCreatedAt")).isEqualTo(heat.getDate("createdAt"));
        assertThat(un).doesNotContainKey("_class");

        // Chạy lại: không tạo trùng.
        long events = mongo.getCollection("notification_events").countDocuments();
        long notifications = mongo.getCollection("user_notifications").countDocuments();
        assertThat(dispatch.dispatchAdvisories()).isZero();
        assertThat(mongo.getCollection("notification_events").countDocuments()).isEqualTo(events);
        assertThat(mongo.getCollection("user_notifications").countDocuments()).isEqualTo(notifications);
    }

    @Test
    @Order(4)
    void escalationIsNotifiedButLowerLevelIsNot() {
        Map<String, List<Advisory>> escalated = new LinkedHashMap<>(baseline);
        Advisory wind = baseline.get(B).get(0);
        escalated.put(B, List.of(new Advisory(AdvisoryType.STRONG_WIND, AdvisoryLevel.DANGER, wind.from(), wind.to(), 70, "km/h"),
                baseline.get(B).get(1)));
        putSnapshot(escalated);
        assertThat(dispatch.dispatchAdvisories()).isGreaterThanOrEqualTo(4);
        String windDanger = advisoryKey(AdvisoryType.STRONG_WIND, B, escalated.get(B).get(0));
        assertThat(keys(U1)).contains(windDanger).hasSize(4);
        assertThat(keys(U6)).contains(windDanger).hasSize(2);
        // DANGER vẫn được báo trong giờ yên lặng.
        assertThat(keys(U7)).contains(windDanger).hasSize(2);
        assertThat(event(windDanger).getString("title")).isEqualTo(name(B) + ": Gió rất mạnh (cấp 8 trở lên), giật 70 km/h");

        // Hạ mức (dông DANGER -> WARNING cùng ngày, gió về WARNING đã báo): không thêm sự kiện / thông báo nào.
        Map<String, List<Advisory>> lowered = new LinkedHashMap<>(baseline);
        Advisory thunder = baseline.get(D).get(0);
        lowered.put(D, List.of(new Advisory(AdvisoryType.THUNDERSTORM, AdvisoryLevel.WARNING, thunder.from(), thunder.to(), 2600,
                "J/kg")));
        putSnapshot(lowered);
        long events = mongo.getCollection("notification_events").countDocuments();
        assertThat(dispatch.dispatchAdvisories()).isZero();
        assertThat(mongo.getCollection("notification_events").countDocuments()).isEqualTo(events);
        assertThat(keys(U2)).hasSize(1);
        putSnapshot(baseline);
    }

    @Test
    @Order(5)
    void rainAlertForUpcomingCommuteWindowOncePerWindowAndDay() {
        // Khung giờ đi làm của U1 bắt đầu ở giờ tròn kế tiếp + 1 (trong 12 giờ tới), dài 1 giờ, không qua nửa đêm.
        LocalDateTime start = LocalDateTime.ofInstant(now, VN).truncatedTo(ChronoUnit.HOURS).plusHours(2);
        if (start.getHour() == 23) {
            start = start.plusHours(1);
        }
        windowStart = start.toLocalTime().format(HH_MM);
        windowEnd = start.plusHours(1).toLocalTime().format(HH_MM);
        windowDate = start.toLocalDate();
        mongo.getCollection("user_preferences").updateOne(new Document("_id", U1), new Document("$set",
                new Document("commuteWindows", List.of(new Document("start", windowStart).append("end", windowEnd)))));
        putSeries(start.atZone(VN).toInstant());

        assertThat(dispatch.dispatchAdvisories()).isGreaterThanOrEqualTo(1);
        String key = "RAIN:" + H + ":" + windowDate + ":" + windowStart + "-" + windowEnd;
        assertThat(keys(U1)).contains(key).hasSize(5);
        // U3 cùng vị trí mặc định nhưng tắt RAIN_ALERT.
        assertThat(keys(U3)).doesNotContain(key);
        Document rain = event(key);
        assertThat(rain.getString("type")).isEqualTo("RAIN_ALERT");
        assertThat(rain.getString("severity")).isEqualTo("INFO");
        assertThat(rain.getString("title")).isEqualTo("Mưa giờ đi làm tại " + name(H) + " (" + windowStart + "–" + windowEnd + ")");
        assertThat(rain.getString("content")).isEqualTo("Khung " + windowStart + "–" + windowEnd + " ngày "
                + windowDate.format(DateTimeFormatter.ofPattern("dd/MM")) + ": 90% khả năng mưa, khoảng 2 mm. Nhớ mang theo áo mưa.");
        assertThat(rain.getString("link")).isEqualTo("/forecast?region=92");
        assertThat(rain.getDate("expiresAt").toInstant())
                .isEqualTo(start.plusHours(1).atZone(VN).toInstant().plus(Duration.ofDays(7)));

        assertThat(dispatch.dispatchAdvisories()).isZero();
        assertThat(mongo.getCollection("notification_events").countDocuments(new Document("dedupeKey", key))).isEqualTo(1);
    }

    // ---------------------------------------------------------------- API đọc / đánh dấu / xóa

    @Test
    @Order(6)
    void listTranslatesFiltersAndPaginates() throws Exception {
        JsonNode vi = data(mvc.perform(get("/api/v1/notifications").header(AUTHORIZATION, bearer(U1))).andExpect(status().isOk()));
        assertThat(vi.path("total").asLong()).isEqualTo(5);
        assertThat(vi.path("unreadCount").asLong()).isEqualTo(5);
        assertThat(vi.path("page").asInt()).isZero();
        assertThat(vi.path("size").asInt()).isEqualTo(20);
        JsonNode items = vi.path("items");
        assertThat(items).hasSize(5);
        // Mới nhất trước (theo createdAt của sự kiện).
        List<OffsetDateTime> created = new ArrayList<>();
        items.forEach(i -> created.add(OffsetDateTime.parse(i.path("createdAt").asText())));
        assertThat(created).isSortedAccordingTo(Comparator.reverseOrder());
        JsonNode heat = find(items, "TEMPERATURE_ALERT");
        assertThat(heat.path("severity").asText()).isEqualTo("DANGER");
        assertThat(heat.path("title").asText()).isEqualTo(name(A) + ": Nắng nóng đặc biệt gay gắt, cao nhất 39,5°C");
        assertThat(heat.path("regionCode").asText()).isEqualTo(A);
        assertThat(heat.path("regionName").asText()).isEqualTo(name(A));
        assertThat(heat.path("link").asText()).isEqualTo("/forecast?region=01");
        assertThat(heat.path("isRead").asBoolean()).isFalse();
        assertThat(heat.path("id").asText()).isEqualTo(event(advisoryKey(AdvisoryType.HEAT_EXTREME, A, baseline.get(A).get(0)))
                .getObjectId("_id").toHexString());

        JsonNode en = data(mvc.perform(get("/api/v1/notifications").header(AUTHORIZATION, bearer(U1)).header("Accept-Language", "en"))
                .andExpect(status().isOk()));
        Advisory a = baseline.get(A).get(0);
        assertThat(find(en.path("items"), "TEMPERATURE_ALERT").path("title").asText())
                .isEqualTo(name(A) + ": Extreme heat, high of 39.5°C");
        assertThat(find(en.path("items"), "TEMPERATURE_ALERT").path("content").asText())
                .isEqualTo("Extreme heat, high of 39.5°C in " + name(A) + ", from " + label(a.from()) + " to " + label(a.to())
                        + ". Follow the forecast and take precautions.");
        assertThat(find(en.path("items"), "RAIN_ALERT").path("title").asText())
                .isEqualTo("Rain during your commute in " + name(H) + " (" + windowStart + "–" + windowEnd + ")");

        mvc.perform(get("/api/v1/notifications").param("type", "severe_weather").header(AUTHORIZATION, bearer(U1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(3))
                .andExpect(jsonPath("$.data.unreadCount").value(5))
                .andExpect(jsonPath("$.data.items[0].type").value("SEVERE_WEATHER"));
        JsonNode p0 = data(mvc.perform(get("/api/v1/notifications").param("size", "3").header(AUTHORIZATION, bearer(U1))));
        JsonNode p1 = data(mvc.perform(get("/api/v1/notifications").param("size", "3").param("page", "1").header(AUTHORIZATION, bearer(U1))));
        assertThat(p0.path("items")).hasSize(3);
        assertThat(p1.path("items")).hasSize(2);
        assertThat(p1.path("total").asLong()).isEqualTo(5);
        assertThat(p1.path("items").findValuesAsText("id")).doesNotContainAnyElementsOf(p0.path("items").findValuesAsText("id"));
        mvc.perform(get("/api/v1/notifications").param("size", "1000").param("page", "-3").header(AUTHORIZATION, bearer(U1)))
                .andExpect(jsonPath("$.data.size").value(100))
                .andExpect(jsonPath("$.data.page").value(0));

        mvc.perform(get("/api/v1/notifications").param("status", "read").header(AUTHORIZATION, bearer(U1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("notification.status.invalid"))
                .andExpect(jsonPath("$.message").value("status chỉ nhận all hoặc unread"));
        mvc.perform(get("/api/v1/notifications").param("type", "SIMULATION").header(AUTHORIZATION, bearer(U1)).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("notification.type.invalid"))
                .andExpect(jsonPath("$.message").value("Invalid notification type: SIMULATION"));
        mvc.perform(get("/api/v1/notifications").param("page", "x").header(AUTHORIZATION, bearer(U1)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.param.invalid"));
    }

    @Test
    @Order(7)
    void markReadReadAllAndDelete() throws Exception {
        String heatId = event(advisoryKey(AdvisoryType.HEAT_EXTREME, A, baseline.get(A).get(0))).getObjectId("_id").toHexString();
        mvc.perform(get("/api/v1/notifications/unread-count").header(AUTHORIZATION, bearer(U1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unreadCount").value(5));
        mvc.perform(post("/api/v1/notifications/" + heatId + "/read").header(AUTHORIZATION, bearer(U1)).header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(heatId))
                .andExpect(jsonPath("$.data.isRead").value(true))
                .andExpect(jsonPath("$.data.title").value(name(A) + ": Extreme heat, high of 39.5°C"));
        Date readAt = mongo.getCollection("user_notifications").find(new Document("userId", U1).append("eventId", new ObjectId(heatId)))
                .first().getDate("readAt");
        assertThat(readAt).isNotNull();
        // Đọc lại: giữ readAt lần đầu.
        mvc.perform(post("/api/v1/notifications/" + heatId + "/read").header(AUTHORIZATION, bearer(U1))).andExpect(status().isOk());
        assertThat(mongo.getCollection("user_notifications").find(new Document("userId", U1).append("eventId", new ObjectId(heatId)))
                .first().getDate("readAt")).isEqualTo(readAt);
        mvc.perform(get("/api/v1/notifications/unread-count").header(AUTHORIZATION, bearer(U1)))
                .andExpect(jsonPath("$.data.unreadCount").value(4));
        mvc.perform(get("/api/v1/notifications").param("status", "unread").header(AUTHORIZATION, bearer(U1)))
                .andExpect(jsonPath("$.data.total").value(4))
                .andExpect(jsonPath("$.data.unreadCount").value(4));

        // Thông báo của người khác / id lạ / không phải ObjectId -> 404.
        for (String[] c : new String[][]{{U5, heatId}, {U1, new ObjectId().toHexString()}, {U1, "abc"}}) {
            mvc.perform(post("/api/v1/notifications/" + c[1] + "/read").header(AUTHORIZATION, bearer(c[0])))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("notification.notFound"))
                    .andExpect(jsonPath("$.message").value("Không tìm thấy thông báo " + c[1]));
        }

        mvc.perform(post("/api/v1/notifications/read-all").header(AUTHORIZATION, bearer(U1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.updated").value(4));
        mvc.perform(post("/api/v1/notifications/read-all").header(AUTHORIZATION, bearer(U1)))
                .andExpect(jsonPath("$.data.updated").value(0));
        // Người khác không bị ảnh hưởng.
        mvc.perform(get("/api/v1/notifications/unread-count").header(AUTHORIZATION, bearer(U4)))
                .andExpect(jsonPath("$.data.unreadCount").value(4));

        mvc.perform(delete("/api/v1/notifications/" + heatId).header(AUTHORIZATION, bearer(U1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("notification.deleted"))
                .andExpect(jsonPath("$.message").value("Đã xóa thông báo"));
        mvc.perform(delete("/api/v1/notifications/" + heatId).header(AUTHORIZATION, bearer(U1)).header("Accept-Language", "en"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Notification " + heatId + " not found"));
        mvc.perform(post("/api/v1/notifications/" + heatId + "/read").header(AUTHORIZATION, bearer(U1))).andExpect(status().isNotFound());
        JsonNode list = data(mvc.perform(get("/api/v1/notifications").header(AUTHORIZATION, bearer(U1))));
        assertThat(list.path("total").asLong()).isEqualTo(4);
        assertThat(list.path("items").findValuesAsText("id")).doesNotContain(heatId);
        // Đã xóa: job chạy lại không tạo lại.
        dispatch.dispatchAdvisories();
        assertThat(data(mvc.perform(get("/api/v1/notifications").header(AUTHORIZATION, bearer(U1)))).path("total").asLong()).isEqualTo(4);
        assertThat(mongo.getCollection("user_notifications").find(new Document("userId", U1).append("eventId", new ObjectId(heatId)))
                .first().getBoolean("deleted")).isTrue();
    }

    // ---------------------------------------------------------------- bản tin sáng

    @Test
    @Order(8)
    void dailySummaryForUsersWhoEnabledIt() throws Exception {
        Map<String, List<Advisory>> withHeat = new LinkedHashMap<>(baseline);
        withHeat.put(H, List.of(new Advisory(AdvisoryType.HEAT, AdvisoryLevel.WARNING, now.minus(1, ChronoUnit.HOURS),
                now.plus(5, ChronoUnit.HOURS), 36.2, "°C")));
        putSnapshot(withHeat);
        // Mặc định DAILY_SUMMARY tắt: chưa ai bật thì không có bản tin.
        long before = mongo.getCollection("notification_events").countDocuments(new Document("type", "DAILY_SUMMARY"));
        dispatch.dispatchDailySummaries();
        assertThat(mongo.getCollection("notification_events").countDocuments(new Document("type", "DAILY_SUMMARY"))).isEqualTo(before);

        saveSettings(U1, settings(true, Map.of("DAILY_SUMMARY", true), "FAVORITES", "WARNING", false, "22:00", "06:00", H));
        assertThat(dispatch.dispatchDailySummaries()).isGreaterThanOrEqualTo(1);
        LocalDate today = LocalDate.now(VN);
        String key = "DAILY:" + H + ":" + today;
        assertThat(keys(U1)).contains(key);
        assertThat(keys(U3)).doesNotContain(key);
        Document daily = event(key);
        boolean rainToday = windowDate.equals(today);
        assertThat(daily.getString("type")).isEqualTo("DAILY_SUMMARY");
        assertThat(daily.getString("severity")).isEqualTo("INFO");
        assertThat(daily.getString("title")).isEqualTo("Bản tin sáng " + today.format(DateTimeFormatter.ofPattern("dd/MM")) + ": " + name(H));
        assertThat(daily.getString("content")).isEqualTo("Nhiệt độ 24–31°C, khả năng mưa " + (rainToday ? 90 : 20)
                + "%, lượng mưa khoảng " + (rainToday ? 2 : 0) + " mm. Lưu ý: Nắng nóng, cao nhất 36,2°C.");
        assertThat(daily.getDate("expiresAt").toInstant())
                .isEqualTo(today.plusDays(1).atStartOfDay(VN).toInstant().plus(Duration.ofDays(7)));
        mvc.perform(get("/api/v1/notifications").param("type", "DAILY_SUMMARY").header(AUTHORIZATION, bearer(U1)).header("Accept-Language", "en"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].title").value("Morning briefing " + today.format(DateTimeFormatter.ofPattern("dd/MM"))
                        + ": " + name(H)))
                .andExpect(jsonPath("$.data.items[0].content").value("Temperature 24–31°C, " + (rainToday ? 90 : 20)
                        + "% chance of rain, about " + (rainToday ? 2 : 0) + " mm of rain. Note: Heat, high of 36.2°C."));
        assertThat(dispatch.dispatchDailySummaries()).isZero();
        putSnapshot(baseline);
    }

    // ---------------------------------------------------------------- thông báo hệ thống

    @Test
    @Order(9)
    void broadcastRequiresAdminAndIsDeliveredLazily() throws Exception {
        String body = broadcast("Bảo trì hệ thống", "Hệ thống bảo trì lúc 23:00", "INFO", "/notifications", 24);
        // Vai trò lấy từ access token; header X-User-Roles do client tự gửi bị bỏ qua.
        for (String[] roles : new String[][]{{}, {"USER"}, {"USER", "RESEARCHER"}, {"ADMINISTRATOR"}}) {
            MockHttpServletRequestBuilder r = json(post("/api/v1/notifications/broadcast"), body)
                    .header(AUTHORIZATION, bearer(U1, roles)).header("X-User-Roles", "ADMIN");
            mvc.perform(r)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("error.forbidden"))
                    .andExpect(jsonPath("$.message").value("Bạn không có quyền thực hiện thao tác này"));
        }
        mvc.perform(get("/api/v1/notifications/broadcasts").header(AUTHORIZATION, bearer(U1, "USER")))
                .andExpect(status().isUnauthorized());
        assertThat(mongo.getCollection("notification_events").countDocuments(new Document("type", "SYSTEM"))).isZero();

        mvc.perform(json(post("/api/v1/notifications/broadcast"), broadcast(" ", "x", "INFO", null, null)).header(AUTHORIZATION, bearer(ADMIN, "ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").value("Cần tiêu đề thông báo"));
        mvc.perform(json(post("/api/v1/notifications/broadcast"), broadcast("t", "x", "HIGH", null, null)).header(AUTHORIZATION, bearer(ADMIN, "ADMIN")).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.severity").value("severity must be INFO, WARNING or DANGER"));
        for (String link : List.of("https://evil.example", "//evil.example", "/a b", "javascript:alert(1)")) {
            mvc.perform(json(post("/api/v1/notifications/broadcast"), broadcast("t", "x", "INFO", link, null)).header(AUTHORIZATION, bearer(ADMIN, "ADMIN")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("notification.broadcast.link.invalid"));
        }
        for (int hours : new int[]{0, 721}) {
            mvc.perform(json(post("/api/v1/notifications/broadcast"), broadcast("t", "x", "INFO", null, hours))
                            .header(AUTHORIZATION, bearer(ADMIN, "ADMIN")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("notification.broadcast.expiresInHours.invalid"))
                    .andExpect(jsonPath("$.message").value("expiresInHours phải từ 1 đến 720 giờ"));
        }
        mvc.perform(json(post("/api/v1/notifications/broadcast"), broadcast("x".repeat(201), "x", "INFO", null, null))
                        .header(AUTHORIZATION, bearer(ADMIN, "ADMIN")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Tiêu đề tối đa 200 ký tự"));

        long u1Unread = unread(U1);
        JsonNode sent = data(mvc.perform(json(post("/api/v1/notifications/broadcast"), body).header(AUTHORIZATION, bearer(ADMIN, "USER", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("notification.broadcast.sent"))
                .andExpect(jsonPath("$.message").value("Đã gửi thông báo hệ thống")));
        String id = sent.path("id").asText();
        assertThat(ObjectId.isValid(id)).isTrue();
        assertThat(sent.path("createdAt").asText()).endsWith("+07:00");
        Document ev = mongo.getCollection("notification_events").find(new Document("_id", new ObjectId(id))).first();
        assertThat(ev.getString("type")).isEqualTo("SYSTEM");
        assertThat(ev.getString("audience")).isEqualTo("ALL");
        assertThat(ev.getString("createdBy")).isEqualTo(ADMIN);
        assertThat(ev.getString("dedupeKey")).startsWith("SYSTEM:");
        assertThat(ev).doesNotContainKeys("messageKey", "_class");
        assertThat(Duration.between(ev.getDate("createdAt").toInstant(), ev.getDate("expiresAt").toInstant())).isEqualTo(Duration.ofHours(24));
        // Chưa ai lấy danh sách: chưa có user_notifications nào.
        assertThat(mongo.getCollection("user_notifications").countDocuments(new Document("eventId", new ObjectId(id)))).isZero();

        // Nhận lười: đếm / lấy danh sách thì tạo; nội dung nguyên văn ở mọi ngôn ngữ.
        assertThat(unread(U1)).isEqualTo(u1Unread + 1);
        assertThat(unread(U1)).isEqualTo(u1Unread + 1);
        mvc.perform(get("/api/v1/notifications").param("type", "SYSTEM").header(AUTHORIZATION, bearer(U1)).header("Accept-Language", "en"))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(id))
                .andExpect(jsonPath("$.data.items[0].title").value("Bảo trì hệ thống"))
                .andExpect(jsonPath("$.data.items[0].content").value("Hệ thống bảo trì lúc 23:00"))
                .andExpect(jsonPath("$.data.items[0].severity").value("INFO"))
                .andExpect(jsonPath("$.data.items[0].link").value("/notifications"))
                .andExpect(jsonPath("$.data.items[0].regionCode").doesNotExist());
        // Người dùng mới (chưa có cài đặt / dữ liệu) cũng nhận; tắt tổng (U5) thì không; giờ yên lặng (U7) chỉ nhận DANGER.
        assertThat(data(mvc.perform(get("/api/v1/notifications").header(AUTHORIZATION, bearer(U8)))).path("total").asLong()).isEqualTo(1);
        assertThat(unread(U5)).isZero();
        assertThat(unread(U6)).isEqualTo(3);
        long u7 = unread(U7);
        mvc.perform(json(post("/api/v1/notifications/broadcast"), broadcast("Cảnh báo khẩn", "Sơ tán", "DANGER", null, null))
                        .header(AUTHORIZATION, bearer(ADMIN, "ADMIN")))
                .andExpect(status().isOk());
        assertThat(unread(U7)).isEqualTo(u7 + 1);
        assertThat(mongo.getCollection("user_notifications").countDocuments(new Document("userId", U7).append("type", "SYSTEM")))
                .isEqualTo(1);
        // Tắt SYSTEM sau khi đã nhận: không nhận thông báo hệ thống mới.
        saveSettings(U6, settings(true, Map.of("TEMPERATURE_ALERT", false, "SYSTEM", false), "FAVORITES", "WARNING", false,
                "22:00", "06:00"));
        assertThat(unread(U6)).isEqualTo(3);

        mvc.perform(get("/api/v1/notifications/broadcasts").param("size", "1").header(AUTHORIZATION, bearer(ADMIN, "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.size").value(1))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].title").value("Cảnh báo khẩn"))
                .andExpect(jsonPath("$.data.items[0].severity").value("DANGER"))
                .andExpect(jsonPath("$.data.items[0].createdBy").value(ADMIN));
        mvc.perform(get("/api/v1/notifications/broadcasts").param("page", "1").param("size", "1").header(AUTHORIZATION, bearer(ADMIN, "ADMIN")))
                .andExpect(jsonPath("$.data.items[0].id").value(id))
                .andExpect(jsonPath("$.data.items[0].link").value("/notifications"))
                .andExpect(jsonPath("$.data.items[0].expiresAt").exists());

        // Dọn: cảnh báo trong cache trở về đánh giá thật từ chuỗi dự báo.
        advisoryService.refresh();
    }

    // ---------------------------------------------------------------- dữ liệu thử

    private static Advisory adv(AdvisoryType type, AdvisoryLevel level, int fromHours, int toHours, double peak, String unit) {
        return new Advisory(type, level, now.plus(fromHours, ChronoUnit.HOURS), now.plus(toHours, ChronoUnit.HOURS), peak, unit);
    }

    private void putSnapshot(Map<String, List<Advisory>> regions) {
        cache.putJson("advisories", "snapshot:all", new AdvisorySnapshot(Instant.now(), regions), Duration.ofHours(1));
    }

    /**
     * Chuỗi theo giờ của H từ 00:00 hôm nay tới hết ngày mai: nhiệt độ 24 + (giờ mod 8) °C, mưa 20 % / 0 mm, riêng mốc kết thúc
     * khung giờ đi làm (bắt đầu {@code windowStartAt}, dài 1 giờ) 90 % / 2 mm.
     */
    private void putSeries(Instant windowStartAt) {
        Instant from = LocalDate.now(VN).atStartOfDay(VN).toInstant();
        Instant rainAt = windowStartAt.plus(1, ChronoUnit.HOURS);
        List<ForecastPoint> points = new ArrayList<>();
        for (Instant t = from; t.isBefore(from.plus(48, ChronoUnit.HOURS)); t = t.plus(1, ChronoUnit.HOURS)) {
            boolean rain = t.equals(rainAt);
            double temp = 24 + LocalDateTime.ofInstant(t, VN).getHour() % 8;
            points.add(ForecastPoint.builder().regionCode(H).forecastTime(t).issuedAt(now)
                    .metrics(new ForecastMetrics(temp, temp, 70.0, 18.0, 10.0, 20.0, rain ? 2.0 : 0.0, rain ? 90.0 : 20.0, 10000.0, 3))
                    .build());
        }
        cache.putJson("advisories", "series:" + H, new ForecastSeries(H, now, Instant.now(), false, points), Duration.ofHours(1));
    }

    private void prefs(String userId, String defaultRegion, List<String> favorites) {
        mongo.getCollection("user_preferences").insertOne(new Document("_id", userId).append("defaultRegionCode", defaultRegion)
                .append("watchedRegionCodes", favorites).append("updatedAt", new Date()));
    }

    /** Vị trí gần nhất của người dùng đã đăng nhập (như POST /api/v1/geo/my-location ghi). */
    private void location(String userId, String regionCode) {
        mongo.getCollection("user_location_contexts").insertOne(new Document("userId", userId).append("sessionId", null)
                .append("regionCode", regionCode)
                .append("location", new Document("type", "Point").append("coordinates", List.of(109.19, 12.24)))
                .append("source", "GPS").append("createdAt", new Date()).append("updatedAt", new Date()));
    }

    private void saveSettings(String userId, String body) throws Exception {
        mvc.perform(json(put("/api/v1/notifications/settings"), body).header(AUTHORIZATION, bearer(userId))).andExpect(status().isOk());
    }

    private String settings(boolean enabled, Map<String, Boolean> types, String scope, String minLevel, boolean quiet, String start,
                            String end) throws Exception {
        return settings(enabled, types, scope, minLevel, quiet, start, end, null);
    }

    private String settings(boolean enabled, Map<String, Boolean> types, String scope, String minLevel, boolean quiet, String start,
                            String end, String defaultRegionCode) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("defaultRegionCode", defaultRegionCode);
        m.put("enabled", enabled);
        m.put("types", types);
        m.put("scope", scope);
        m.put("minLevel", minLevel);
        m.put("quietHours", Map.of("enabled", quiet, "start", start, "end", end));
        return json.writeValueAsString(m);
    }

    private String broadcast(String title, String content, String severity, String link, Integer hours) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", title);
        m.put("content", content);
        m.put("severity", severity);
        m.put("link", link);
        m.put("expiresInHours", hours);
        return json.writeValueAsString(m);
    }

    /** dedupeKey của các thông báo (chưa xóa hay đã xóa) của người dùng. */
    private List<String> keys(String userId) {
        List<ObjectId> ids = new ArrayList<>();
        mongo.getCollection("user_notifications").find(new Document("userId", userId)).forEach(d -> ids.add(d.getObjectId("eventId")));
        List<String> out = new ArrayList<>();
        mongo.getCollection("notification_events").find(new Document("_id", new Document("$in", ids)))
                .forEach(d -> out.add(d.getString("dedupeKey")));
        return out;
    }

    private Document event(String dedupeKey) {
        Document d = mongo.getCollection("notification_events").find(new Document("dedupeKey", dedupeKey)).first();
        assertThat(d).as("sự kiện " + dedupeKey).isNotNull();
        return d;
    }

    private static String advisoryKey(AdvisoryType type, String code, Advisory a) {
        return "ADVISORY:" + type + ":" + code + ":" + LocalDate.ofInstant(a.from(), VN) + ":" + a.level();
    }

    private long unread(String userId) throws Exception {
        return data(mvc.perform(get("/api/v1/notifications/unread-count").header(AUTHORIZATION, bearer(userId))).andExpect(status().isOk()))
                .path("unreadCount").asLong();
    }

    private static JsonNode find(JsonNode items, String type) {
        for (JsonNode i : items) {
            if (type.equals(i.path("type").asText())) {
                return i;
            }
        }
        throw new AssertionError("không có thông báo " + type);
    }

    private void applyValidator(String collection, String validatorJson) {
        Document validator = Document.parse(validatorJson);
        MongoDatabase db = mongo.getDb();
        if (db.listCollectionNames().into(new ArrayList<>()).contains(collection)) {
            db.runCommand(new Document("collMod", collection).append("validator", validator)
                    .append("validationLevel", "strict").append("validationAction", "error"));
        } else {
            db.createCollection(collection, new CreateCollectionOptions().validationOptions(new ValidationOptions()
                    .validator(validator).validationLevel(ValidationLevel.STRICT).validationAction(ValidationAction.ERROR)));
        }
    }

    private JsonNode data(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String name(String code) {
        return catalog.province(code).orElseThrow().name();
    }

    private static String label(Instant t) {
        return t.atZone(VN).format(TIME_LABEL);
    }
}
