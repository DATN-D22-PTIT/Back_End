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
import com.weather.service1.model.ForecastMetrics;
import com.weather.service1.model.ForecastSeries;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.service.WeatherIngestionService;
import com.weather.service1.support.AbstractIntegrationTest;
import com.weather.service1.util.TimeUtils;
import org.bson.Document;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Job làm mới cảnh báo từ dự báo theo giờ của service2 (stub qua RestClient @LoadBalanced + SimpleDiscoveryClient), cảnh báo 48
 * giờ tới, mưa giờ đi làm và địa điểm yêu thích. Collection user_preferences của DB thử được gắn đúng validator của
 * database/mongodb/02_init_weather_db.js. service1 không ghi hourly_forecasts (thuộc service2).
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AdvisoryApiTest extends AbstractIntegrationTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String USER = "65f0000000000000000000a1";
    private static final String NEW_USER = "65f0000000000000000000a2";
    private static final String PREFS = "user_preferences";

    /** Bản sao validator user_preferences của 02_init_weather_db.js (kèm commuteWindows). */
    private static final String PREFS_VALIDATOR = """
            {"$jsonSchema": {"bsonType": "object", "properties": {
              "_id": {"bsonType": ["string", "objectId"]},
              "defaultRegionCode": {"bsonType": ["string", "null"]},
              "tempUnit": {"bsonType": "string", "enum": ["C", "F"]},
              "windUnit": {"bsonType": "string", "enum": ["kmh", "ms"]},
              "language": {"bsonType": "string", "enum": ["vi", "en"]},
              "themeMode": {"bsonType": "string", "enum": ["auto", "light", "dark"]},
              "watchedRegionCodes": {"bsonType": "array", "items": {"bsonType": "string"}},
              "commuteWindows": {"bsonType": "array", "items": {"bsonType": "object", "required": ["start", "end"],
                "properties": {
                  "start": {"bsonType": "string", "pattern": "^([01][0-9]|2[0-3]):[0-5][0-9]$"},
                  "end": {"bsonType": "string", "pattern": "^([01][0-9]|2[0-3]):[0-5][0-9]$"}}}},
              "updatedAt": {"bsonType": "date"}}}}""";

    @Autowired
    WeatherIngestionService ingestion;
    @Autowired
    AdvisoryService advisoryService;
    @Autowired
    UnitCatalog catalog;
    @Autowired
    ObjectMapper json;
    @Autowired
    GeoCache cache;

    // ---------------------------------------------------------------- job làm mới cảnh báo (service2)

    @Test
    @Order(1)
    void refreshJobReadsHourlyForecastsFromService2() throws Exception {
        STUB.service2GeneratedAt = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(1, ChronoUnit.HOURS);
        int calls = STUB.service2Calls.get();
        assertThat(advisoryService.runRefreshJob()).isEqualTo(34);

        // Tuần tự 34 tỉnh, mỗi tỉnh một request: locationId = mã tỉnh, 48 + 1 mốc từ giờ hiện tại (không truyền date).
        assertThat(STUB.service2Calls.get()).isEqualTo(calls + 34);
        assertThat(STUB.service2Locations).containsExactlyInAnyOrderElementsOf(
                catalog.provinces().stream().map(UnitCatalog.ProvinceInfo::code).toList());
        assertThat(STUB.lastService2Query).containsEntry("hours", "49").doesNotContainKey("date");
        // service1 không còn ghi / tạo hourly_forecasts.
        assertThat(mongo.getDb().listCollectionNames().into(new ArrayList<>())).doesNotContain("hourly_forecasts");

        ForecastSeries hn = cache.getJson("advisories", "series:01", ForecastSeries.class).orElseThrow();
        assertThat(hn.issuedAt()).isEqualTo(STUB.service2GeneratedAt);
        assertThat(hn.points()).hasSize(49);
        ForecastMetrics m = hn.points().get(0).getMetrics();
        // Điểm sương Magnus từ 28 °C / 70 %, gió 2,8 m/s -> km/h, xác suất mưa 0,1 -> %.
        assertThat(m.dewPoint()).isEqualTo(22.0);
        assertThat(m.windSpeed()).isEqualTo(10.1);
        assertThat(m.precipitationProbability()).isEqualTo(10.0);
        assertThat(m.temp()).isEqualTo(28.0);

        mvc.perform(get("/api/v1/map/advisories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.issuedAt").value(TimeUtils.iso(STUB.service2GeneratedAt)))
                .andExpect(jsonPath("$.data.horizonHours").value(48))
                .andExpect(jsonPath("$.data.items.length()").value(0));
    }

    // ---------------------------------------------------------------- cảnh báo

    @Test
    @Order(2)
    void advisoriesListIsSortedByLevelThenStartAndTranslated() throws Exception {
        seedAdvisoryScenario();
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        ResultActions vi = mvc.perform(get("/api/v1/map/advisories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.issuedAt").value(TimeUtils.iso(STUB.service2GeneratedAt)))
                .andExpect(jsonPath("$.data.horizonHours").value(48))
                .andExpect(jsonPath("$.data.items.length()").value(5));
        expectItem(vi, 0, "08", "COLD_SEVERE", "DANGER", at(tomorrow, 0), at(tomorrow.plusDays(1), 0), 12.5, "°C",
                "Rét hại, nhiệt độ trung bình ngày 12,5°C");
        expectItem(vi, 1, "56", "STRONG_WIND", "DANGER", at(tomorrow, 9), at(tomorrow, 11), 64.8, "km/h",
                "Gió rất mạnh (cấp 8 trở lên), giật 64,8 km/h");
        expectItem(vi, 2, "01", "HEAT_EXTREME", "DANGER", at(tomorrow, 12), at(tomorrow, 16), 39.5, "°C",
                "Nắng nóng đặc biệt gay gắt, cao nhất 39,5°C");
        expectItem(vi, 3, "79", "HEAVY_RAIN", "WARNING", at(tomorrow, 7), at(tomorrow, 16), 63.0, "mm",
                "Mưa lớn, 63 mm trong 24 giờ");
        // Đà Nẵng tháng 10: độ ẩm cao nhưng không phải nồm ẩm (chỉ miền Bắc / Bắc Trung Bộ, tháng 1-4).
        expectItem(vi, 4, "48", "FOG", "INFO", at(tomorrow, 5), at(tomorrow, 7), 800.0, "m", "Sương mù, tầm nhìn 800 m");

        mvc.perform(get("/api/v1/map/advisories").header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].type").value("COLD_SEVERE"))
                .andExpect(jsonPath("$.data.items[0].title").value("Damaging cold, daily mean 12.5°C"))
                .andExpect(jsonPath("$.data.items[1].title").value("Very strong wind (Beaufort 8+), gusts 64.8 km/h"))
                .andExpect(jsonPath("$.data.items[2].title").value("Extreme heat, high of 39.5°C"))
                .andExpect(jsonPath("$.data.items[3].title").value("Heavy rain, 63 mm in 24 hours"))
                .andExpect(jsonPath("$.data.items[4].title").value("Fog, visibility 800 m"))
                // Tên tỉnh là dữ liệu, giữ tiếng Việt.
                .andExpect(jsonPath("$.data.items[0].regionName").value(name("08")));
    }

    @Test
    @Order(3)
    void service2DownKeepsPreviousSnapshot() throws Exception {
        Instant issuedAt = STUB.service2GeneratedAt;
        STUB.service2Down = true;
        try {
            int calls = STUB.service2Calls.get();
            assertThat(advisoryService.runRefreshJob()).isZero();
            assertThat(STUB.service2Calls.get()).isEqualTo(calls + 34);
            // Mọi tỉnh lỗi: giữ chuỗi trước, cảnh báo không đổi.
            mvc.perform(get("/api/v1/map/advisories"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.issuedAt").value(TimeUtils.iso(issuedAt)))
                    .andExpect(jsonPath("$.data.items.length()").value(5))
                    .andExpect(jsonPath("$.data.items[3].type").value("HEAVY_RAIN"));
            assertThat(cache.getJson("advisories", "series:79", ForecastSeries.class).orElseThrow().issuedAt())
                    .isEqualTo(issuedAt);
        } finally {
            STUB.service2Down = false;
        }
    }

    @Test
    @Order(4)
    void regionAdvisoryIncludesCommuteRainForTodayAndTomorrow() throws Exception {
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        JsonNode data = data(mvc.perform(get("/api/v1/map/advisories/79")).andExpect(status().isOk()));
        assertThat(data.path("regionCode").asText()).isEqualTo("79");
        assertThat(data.path("regionName").asText()).isEqualTo(name("79"));
        assertThat(data.path("issuedAt").asText()).isEqualTo(TimeUtils.iso(STUB.service2GeneratedAt));
        assertThat(data.path("items")).hasSize(1);
        assertThat(data.path("items").get(0).path("type").asText()).isEqualTo("HEAVY_RAIN");
        assertThat(data.path("items").get(0).path("title").asText()).isEqualTo("Mưa lớn, 63 mm trong 24 giờ");
        JsonNode commute = data.path("commute");
        JsonNode morning = commute(commute, "TOMORROW", "07:00");
        assertThat(morning.path("date").asText()).isEqualTo(tomorrow.toString());
        assertThat(morning.path("end").asText()).isEqualTo("09:00");
        assertThat(morning.path("maxPrecipitationProbability").asDouble()).isEqualTo(70.0);
        assertThat(morning.path("precipitationSum").asDouble()).isEqualTo(3.0);
        assertThat(morning.path("verdict").asText()).isEqualTo("RAIN");
        assertThat(morning.path("message").asText()).isEqualTo("07:00–09:00: 70% khả năng mưa, khoảng 3 mm");
        JsonNode evening = commute(commute, "TOMORROW", "17:00");
        assertThat(evening.path("verdict").asText()).isEqualTo("DRY");
        assertThat(evening.path("message").asText()).isEqualTo("17:00–19:00: khô ráo");
        // Khung của hôm nay đã kết thúc thì không trả.
        Instant now = Instant.now();
        for (String[] w : new String[][]{{"07:00", "09:00"}, {"17:00", "19:00"}}) {
            boolean ended = !LocalDate.now(VN).atTime(java.time.LocalTime.parse(w[1])).atZone(VN).toInstant().isAfter(now);
            assertThat(commute(commute, "TODAY", w[0]) == null).isEqualTo(ended);
        }

        // Khung giờ theo tham số (sắp lại theo giờ bắt đầu), tiếng Anh.
        JsonNode en = data(mvc.perform(get("/api/v1/map/advisories/79").param("commute", "10:00-11:00, 07:00-09:00")
                .header("Accept-Language", "en")).andExpect(status().isOk()));
        assertThat(commute(en.path("commute"), "TOMORROW", "07:00").path("message").asText())
                .isEqualTo("07:00–09:00: 70% chance of rain, about 3 mm");
        JsonNode late = commute(en.path("commute"), "TOMORROW", "10:00");
        assertThat(late.path("verdict").asText()).isEqualTo("MAYBE");
        assertThat(late.path("message").asText()).isEqualTo("10:00–11:00: possible rain, 45% chance, about 0 mm");
        assertThat(commute(en.path("commute"), "TOMORROW", "17:00")).isNull();
        assertThat(en.path("items").get(0).path("title").asText()).isEqualTo("Heavy rain, 63 mm in 24 hours");

        JsonNode fogRegion = data(mvc.perform(get("/api/v1/map/advisories/48")).andExpect(status().isOk()));
        assertThat(fogRegion.path("items").findValuesAsText("type")).containsExactly("FOG");
        // Tỉnh chỉ có dữ liệu stub: không cảnh báo, giờ đi làm khô ráo.
        JsonNode quiet = data(mvc.perform(get("/api/v1/map/advisories/96")).andExpect(status().isOk()));
        assertThat(quiet.path("items")).isEmpty();
        assertThat(quiet.path("issuedAt").asText()).isEqualTo(TimeUtils.iso(STUB.service2GeneratedAt));
        assertThat(quiet.path("commute").findValuesAsText("verdict")).isNotEmpty().containsOnly("DRY");
    }

    @Test
    @Order(5)
    void regionAdvisoryRejectsUnknownRegionAndInvalidCommute() throws Exception {
        mvc.perform(get("/api/v1/map/advisories/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("boundary.province.notFound"))
                .andExpect(jsonPath("$.message").value("Không tìm thấy tỉnh/thành phố 99"));
        mvc.perform(get("/api/v1/map/advisories/99").header("Accept-Language", "en"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Province/city 99 not found"));
        for (String bad : List.of("7:00-9:00", "09:00-07:00", "08:00-08:00", "abc", ",", "07:00-09:00-10:00",
                "07:00-08:00,08:00-09:00,09:00-10:00,10:00-11:00")) {
            mvc.perform(get("/api/v1/map/advisories/79").param("commute", bad))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("advisory.commute.invalid"))
                    .andExpect(jsonPath("$.message").value(
                            "Khung giờ đi làm không hợp lệ: cần 1 đến 3 khung dạng HH:mm-HH:mm, giờ bắt đầu trước giờ kết thúc"));
        }
        mvc.perform(get("/api/v1/map/advisories/79").param("commute", "25:00-26:00").header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(
                        "Invalid commute windows: 1 to 3 windows formatted HH:mm-HH:mm are required, each starting before it ends"));
    }

    // ---------------------------------------------------------------- địa điểm yêu thích

    @Test
    @Order(6)
    void favoritesRequireLogin() throws Exception {
        applyValidator(PREFS, PREFS_VALIDATOR);
        mvc.perform(get("/api/v1/geo/favorites"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("error.unauthorized"))
                .andExpect(jsonPath("$.message").value("Bạn chưa đăng nhập hoặc phiên đăng nhập đã hết hạn"));
        mvc.perform(get("/api/v1/geo/favorites").header("X-User-Id", " ").header("Accept-Language", "en"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("You are not signed in or your session has expired"));
        mvc.perform(json(put("/api/v1/geo/favorites"), "{\"regionCodes\":[\"01\"]}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.unauthorized"));
        mvc.perform(json(put("/api/v1/geo/favorites/commute"), "{\"windows\":[{\"start\":\"07:00\",\"end\":\"08:00\"}]}"))
                .andExpect(status().isUnauthorized());
        assertThat(mongo.getCollection(PREFS).countDocuments()).isZero();
    }

    @Test
    @Order(7)
    void favoritesSaveRegionsWithWeatherAndAdvisories() throws Exception {
        assertThat(ingestion.runProvinceJob()).isEqualTo(36);
        // Bản ghi có sẵn của nơi khác (tùy chọn hiển thị): service1 không được ghi đè.
        mongo.getCollection(PREFS).insertOne(new Document("_id", USER).append("defaultRegionCode", "01").append("tempUnit", "F")
                .append("language", "en").append("themeMode", "dark").append("watchedRegionCodes", List.of("04"))
                .append("updatedAt", new Date()));

        mvc.perform(get("/api/v1/geo/favorites").header(AUTHORIZATION, bearer(NEW_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions.length()").value(0))
                .andExpect(jsonPath("$.data.commuteWindows.length()").value(2))
                .andExpect(jsonPath("$.data.commuteWindows[0].start").value("07:00"))
                .andExpect(jsonPath("$.data.commuteWindows[0].end").value("09:00"))
                .andExpect(jsonPath("$.data.commuteWindows[1].start").value("17:00"))
                .andExpect(jsonPath("$.data.commuteWindows[1].end").value("19:00"));
        assertThat(mongo.getCollection(PREFS).countDocuments(new Document("_id", NEW_USER))).as("GET không tạo bản ghi").isZero();
        mvc.perform(get("/api/v1/geo/favorites").header(AUTHORIZATION, bearer(USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions.length()").value(1))
                .andExpect(jsonPath("$.data.regions[0].regionCode").value("04"))
                .andExpect(jsonPath("$.data.regions[0].advisories.length()").value(0));

        Document hn = mongo.getCollection("region_weather_current").find(new Document("_id", "01")).first()
                .get("metrics", Document.class);
        mvc.perform(json(put("/api/v1/geo/favorites"), "{\"regionCodes\":[\"01\",\"79\",\"01\",\" 48 \"]}").header(AUTHORIZATION, bearer(USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions.length()").value(3))
                .andExpect(jsonPath("$.data.regions[0].regionCode").value("01"))
                .andExpect(jsonPath("$.data.regions[0].regionName").value(name("01")))
                .andExpect(jsonPath("$.data.regions[0].weather.temp").value(hn.getDouble("temp")))
                .andExpect(jsonPath("$.data.regions[0].weather.weatherCode").value(61))
                .andExpect(jsonPath("$.data.regions[0].weather.isDay").value(true))
                .andExpect(jsonPath("$.data.regions[0].weather.precipitationProbability").value(35.0))
                .andExpect(jsonPath("$.data.regions[0].advisories.length()").value(1))
                .andExpect(jsonPath("$.data.regions[0].advisories[0].type").value("HEAT_EXTREME"))
                .andExpect(jsonPath("$.data.regions[0].advisories[0].level").value("DANGER"))
                .andExpect(jsonPath("$.data.regions[0].advisories[0].title").value("Nắng nóng đặc biệt gay gắt, cao nhất 39,5°C"))
                .andExpect(jsonPath("$.data.regions[1].regionCode").value("79"))
                .andExpect(jsonPath("$.data.regions[1].advisories[0].type").value("HEAVY_RAIN"))
                .andExpect(jsonPath("$.data.regions[2].regionCode").value("48"))
                .andExpect(jsonPath("$.data.regions[2].advisories.length()").value(1))
                .andExpect(jsonPath("$.data.regions[2].advisories[0].type").value("FOG"))
                .andExpect(jsonPath("$.data.commuteWindows.length()").value(2));
        Document doc = mongo.getCollection(PREFS).find(new Document("_id", USER)).first();
        assertThat(doc.get("_id")).isInstanceOf(String.class);
        assertThat(doc.getList("watchedRegionCodes", String.class)).containsExactly("01", "79", "48");
        assertThat(doc.getString("tempUnit")).isEqualTo("F");
        assertThat(doc.getString("language")).isEqualTo("en");
        assertThat(doc.getString("themeMode")).isEqualTo("dark");
        assertThat(doc.getString("defaultRegionCode")).isEqualTo("01");
        assertThat(doc.getDate("updatedAt")).isNotNull();
        assertThat(doc).doesNotContainKeys("_class", "commuteWindows");

        mvc.perform(get("/api/v1/geo/favorites").header(AUTHORIZATION, bearer(USER)).header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions[0].advisories[0].title").value("Extreme heat, high of 39.5°C"))
                .andExpect(jsonPath("$.data.regions[2].advisories[0].title").value("Fog, visibility 800 m"));
    }

    @Test
    @Order(8)
    void favoritesValidateRegionCodes() throws Exception {
        List<String> codes = catalog.provinces().stream().map(UnitCatalog.ProvinceInfo::code).toList();
        String eleven = json.writeValueAsString(Map.of("regionCodes", codes.subList(0, 11)));
        mvc.perform(json(put("/api/v1/geo/favorites"), eleven).header(AUTHORIZATION, bearer(NEW_USER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("geo.favorites.tooMany"))
                .andExpect(jsonPath("$.message").value("Chỉ lưu được tối đa 10 địa điểm yêu thích"));
        mvc.perform(json(put("/api/v1/geo/favorites"), eleven).header(AUTHORIZATION, bearer(NEW_USER)).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("You can save at most 10 favourite places"));
        // 10 mã khác nhau + 1 mã trùng: hợp lệ sau khi bỏ trùng.
        List<String> tenAndDuplicate = new ArrayList<>(codes.subList(0, 10));
        tenAndDuplicate.add(codes.get(0));
        mvc.perform(json(put("/api/v1/geo/favorites"), json.writeValueAsString(Map.of("regionCodes", tenAndDuplicate)))
                        .header(AUTHORIZATION, bearer(NEW_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions.length()").value(10));
        for (String bad : List.of("99", "00070")) {
            mvc.perform(json(put("/api/v1/geo/favorites"), "{\"regionCodes\":[\"01\",\"" + bad + "\"]}").header(AUTHORIZATION, bearer(NEW_USER)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("geo.favorites.region.invalid"))
                    .andExpect(jsonPath("$.message").value("Mã tỉnh/thành phố không hợp lệ: " + bad));
        }
        mvc.perform(json(put("/api/v1/geo/favorites"), "{}").header(AUTHORIZATION, bearer(NEW_USER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors.regionCodes").exists());
        mvc.perform(json(put("/api/v1/geo/favorites"), "{\"regionCodes\":[\" \"]}").header(AUTHORIZATION, bearer(NEW_USER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['regionCodes[0]']").exists());
        // Danh sách rỗng: xóa hết địa điểm yêu thích.
        mvc.perform(json(put("/api/v1/geo/favorites"), "{\"regionCodes\":[]}").header(AUTHORIZATION, bearer(NEW_USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions.length()").value(0));
        assertThat(mongo.getCollection(PREFS).find(new Document("_id", NEW_USER)).first().getList("watchedRegionCodes", String.class))
                .isEmpty();
    }

    @Test
    @Order(9)
    void favoritesSaveCommuteWindowsUsedByRegionAdvisory() throws Exception {
        mvc.perform(json(put("/api/v1/geo/favorites/commute"), "{\"windows\":[{\"start\":\"07:30\",\"end\":\"08:30\"}]}")
                        .header(AUTHORIZATION, bearer(USER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commuteWindows.length()").value(1))
                .andExpect(jsonPath("$.data.commuteWindows[0].start").value("07:30"))
                .andExpect(jsonPath("$.data.commuteWindows[0].end").value("08:30"))
                .andExpect(jsonPath("$.data.regions.length()").value(3));
        Document doc = mongo.getCollection(PREFS).find(new Document("_id", USER)).first();
        assertThat(doc.getList("commuteWindows", Document.class)).containsExactly(new Document("start", "07:30").append("end", "08:30"));
        assertThat(doc.getList("watchedRegionCodes", String.class)).containsExactly("01", "79", "48");
        assertThat(doc.getString("tempUnit")).isEqualTo("F");

        // Không truyền commute: dùng khung đã lưu của người dùng (access token); tham số commute vẫn được ưu tiên.
        JsonNode mine = data(mvc.perform(get("/api/v1/map/advisories/79").header(AUTHORIZATION, bearer(USER))).andExpect(status().isOk()));
        assertThat(mine.path("commute").findValuesAsText("start")).containsOnly("07:30");
        JsonNode morning = commute(mine.path("commute"), "TOMORROW", "07:30");
        assertThat(morning.path("precipitationSum").asDouble()).isEqualTo(1.5);
        assertThat(morning.path("verdict").asText()).isEqualTo("RAIN");
        assertThat(morning.path("message").asText()).isEqualTo("07:30–08:30: 70% khả năng mưa, khoảng 1,5 mm");
        JsonNode param = data(mvc.perform(get("/api/v1/map/advisories/79").param("commute", "17:00-19:00").header(AUTHORIZATION, bearer(USER)))
                .andExpect(status().isOk()));
        assertThat(param.path("commute").findValuesAsText("start")).containsOnly("17:00");

        for (String bad : List.of("{\"windows\":[]}",
                "{\"windows\":[{\"start\":\"09:00\",\"end\":\"08:00\"}]}",
                "{\"windows\":[{\"start\":\"06:00\",\"end\":\"07:00\"},{\"start\":\"07:00\",\"end\":\"08:00\"},"
                        + "{\"start\":\"17:00\",\"end\":\"18:00\"},{\"start\":\"18:00\",\"end\":\"19:00\"}]}")) {
            mvc.perform(json(put("/api/v1/geo/favorites/commute"), bad).header(AUTHORIZATION, bearer(USER)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("advisory.commute.invalid"));
        }
        mvc.perform(json(put("/api/v1/geo/favorites/commute"), "{\"windows\":[{\"start\":\"7:30\",\"end\":\"08:30\"}]}")
                        .header(AUTHORIZATION, bearer(USER)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors['windows[0].start']").value("Giờ phải có dạng HH:mm (00:00 đến 23:59)"));
        mvc.perform(json(put("/api/v1/geo/favorites/commute"), "{}").header(AUTHORIZATION, bearer(USER)).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.windows").value("A list of time windows (windows) is required"));
        // Lần ghi lỗi không làm đổi khung đã lưu.
        assertThat(mongo.getCollection(PREFS).find(new Document("_id", USER)).first().getList("commuteWindows", Document.class))
                .hasSize(1);
    }

    // ---------------------------------------------------------------- dữ liệu thử

    /**
     * Lượt mới của service2 (generatedAt + 1 giờ), 5 tỉnh có kịch bản vào ngày mai (giờ VN, đơn vị service2: gió m/s, xác suất
     * 0–1): 01 nắng nóng đặc biệt gay gắt, 08 rét hại, 56 gió cấp 8, 79 mưa lớn + mưa giờ đi làm buổi sáng, 48 sương mù.
     */
    private void seedAdvisoryScenario() {
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        STUB.service2GeneratedAt = STUB.service2GeneratedAt.plus(1, ChronoUnit.HOURS);
        STUB.service2Scenarios.put("01", (t, m) -> {
            if (t.toLocalDate().equals(tomorrow)) {
                switch (t.getHour()) {
                    case 12 -> m.put("temperature", 36.0);
                    case 13 -> m.put("temperature", 37.5);
                    case 14 -> m.put("temperature", 39.5);
                    case 15 -> m.put("temperature", 38.0);
                    default -> {
                    }
                }
            }
        });
        STUB.service2Scenarios.put("08", (t, m) -> {
            if (t.toLocalDate().equals(tomorrow)) {
                m.put("temperature", 12.5);
            }
        });
        STUB.service2Scenarios.put("56", (t, m) -> {
            if (t.equals(tomorrow.atTime(9, 0))) {
                m.put("windSpeed", 18.0);
            } else if (t.equals(tomorrow.atTime(10, 0))) {
                m.put("windSpeed", 12.5);
            }
        });
        STUB.service2Scenarios.put("79", (t, m) -> {
            if (!t.toLocalDate().equals(tomorrow)) {
                return;
            }
            int h = t.getHour();
            if (h == 8 || h == 9) {
                m.put("precipitationProbability", 0.7);
                m.put("precipitationMm", 1.5);
            } else if (h == 11) {
                m.put("precipitationProbability", 0.45);
            } else if (h >= 13 && h <= 16) {
                m.put("precipitationProbability", 0.9);
                m.put("precipitationMm", 15.0);
            }
        });
        STUB.service2Scenarios.put("48", (t, m) -> {
            if (!t.toLocalDate().equals(tomorrow)) {
                return;
            }
            int h = t.getHour();
            if (h >= 1 && h <= 4) {
                m.put("humidity", 95.0);
                m.put("temperature", 22.0);
            } else if (h == 5 || h == 6) {
                m.put("humidity", 85.0);
                m.put("visibility", 800.0);
            }
        });
        assertThat(advisoryService.runRefreshJob()).isEqualTo(34);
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

    private static void expectItem(ResultActions r, int i, String code, String type, String level, Instant from, Instant to,
                                   double peak, String unit, String title) throws Exception {
        String p = "$.data.items[" + i + "].";
        r.andExpect(jsonPath(p + "regionCode").value(code))
                .andExpect(jsonPath(p + "type").value(type))
                .andExpect(jsonPath(p + "level").value(level))
                .andExpect(jsonPath(p + "from").value(TimeUtils.iso(from)))
                .andExpect(jsonPath(p + "to").value(TimeUtils.iso(to)))
                .andExpect(jsonPath(p + "peakValue").value(peak))
                .andExpect(jsonPath(p + "unit").value(unit))
                .andExpect(jsonPath(p + "title").value(title));
    }

    private JsonNode data(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
    }

    /** Mục mưa giờ đi làm theo ngày + giờ bắt đầu, không có -> null. */
    private static JsonNode commute(JsonNode commute, String day, String start) {
        for (JsonNode c : commute) {
            if (day.equals(c.path("day").asText()) && start.equals(c.path("start").asText())) {
                return c;
            }
        }
        return null;
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private String name(String code) {
        return catalog.province(code).orElseThrow().name();
    }

    private static Instant at(LocalDate date, int hour) {
        return date.atTime(hour, 0).atZone(VN).toInstant();
    }
}
