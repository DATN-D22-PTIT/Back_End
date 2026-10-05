package com.weather.service1;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.MongoWriteException;
import com.mongodb.client.MongoDatabase;
import com.mongodb.client.model.CreateCollectionOptions;
import com.mongodb.client.model.ValidationAction;
import com.mongodb.client.model.ValidationLevel;
import com.mongodb.client.model.ValidationOptions;
import com.weather.service1.client.OpenMeteoClient;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.scheduler.JobLockManager;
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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dự báo theo giờ (job + hourly_forecasts), cảnh báo 48 giờ tới, mưa giờ đi làm và địa điểm yêu thích. Collection
 * hourly_forecasts / user_preferences của DB thử được gắn đúng validator của database/mongodb/02_init_weather_db.js để mọi
 * bản ghi service1 ghi phải hợp lệ như trên weather_db thật.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AdvisoryApiTest extends AbstractIntegrationTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final String USER = "65f0000000000000000000a1";
    private static final String NEW_USER = "65f0000000000000000000a2";
    private static final String HOURLY = "hourly_forecasts";
    private static final String PREFS = "user_preferences";

    /** Bản sao validator hourly_forecasts của 02_init_weather_db.js (forecastProps + FORECAST_SOURCE_RULE). */
    private static final String HOURLY_VALIDATOR = """
            {"$jsonSchema": {"bsonType": "object",
              "required": ["regionCode", "forecastTime", "issuedAt", "metrics", "sourceType"],
              "properties": {
                "regionCode": {"bsonType": "string"},
                "forecastTime": {"bsonType": "date"},
                "issuedAt": {"bsonType": "date"},
                "metrics": {"bsonType": "object", "properties": {
                  "temp": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "feelsLike": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "humidity": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "cloudCover": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "windSpeed": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "windDirection": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "windGusts": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "precipitation": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "rain": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "pressure": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "uvIndex": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "weatherCode": {"bsonType": ["double", "int", "long", "decimal", "null"]},
                  "isDay": {"bsonType": ["bool", "int", "null"]}}},
                "sourceType": {"bsonType": "string", "enum": ["AI_MODEL", "EXTERNAL_API"]},
                "sourceCode": {"bsonType": ["string", "null"]},
                "modelVersionId": {"bsonType": ["objectId", "string", "null"]},
                "createdAt": {"bsonType": "date"}},
              "anyOf": [
                {"properties": {"sourceType": {"enum": ["AI_MODEL"]}, "modelVersionId": {"bsonType": ["objectId", "string"]}},
                 "required": ["modelVersionId"]},
                {"properties": {"sourceType": {"enum": ["EXTERNAL_API"]}, "sourceCode": {"bsonType": "string"}},
                 "required": ["sourceCode"]}]}}""";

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

    /** Lượt phát hành đầu tiên của job (các lượt sau: +1 giờ, +2 giờ; dữ liệu dựng sẵn: +3 giờ). */
    private static Instant issued;
    private static int pointsPerRegion;

    @Autowired
    WeatherIngestionService ingestion;
    @Autowired
    AdvisoryService advisoryService;
    @Autowired
    UnitCatalog catalog;
    @Autowired
    ObjectMapper json;

    // ---------------------------------------------------------------- job dự báo theo giờ

    @Test
    @Order(1)
    void forecastJobFetchesAllProvincesInOneRequestAndUpserts() {
        applyValidator(HOURLY, HOURLY_VALIDATOR);
        var coll = mongo.getCollection(HOURLY);
        Map<String, Document> indexes = new java.util.HashMap<>();
        coll.listIndexes().forEach(d -> indexes.put(d.getString("name"), d));
        assertThat(indexes.get("ux_hourly_forecast").get("key", Document.class)).isEqualTo(Document.parse(
                "{regionCode: 1, forecastTime: 1, issuedAt: 1, sourceType: 1, sourceCode: 1, modelVersionId: 1}"));
        assertThat(indexes.get("ux_hourly_forecast").getBoolean("unique")).isTrue();
        assertThat(indexes.get("ix_hourly_latest").get("key", Document.class))
                .isEqualTo(Document.parse("{regionCode: 1, forecastTime: 1, issuedAt: -1}"));
        // Validator đang bật: EXTERNAL_API thiếu sourceCode bị từ chối.
        assertThatThrownBy(() -> coll.insertOne(new Document("regionCode", "01").append("forecastTime", new Date())
                .append("issuedAt", new Date()).append("metrics", new Document()).append("sourceType", "EXTERNAL_API")))
                .isInstanceOf(MongoWriteException.class);

        issued = JobLockManager.slotStart(Duration.ofHours(1), Instant.now()).minus(3, ChronoUnit.HOURS);
        int calls = STUB.openMeteoHourlyCalls.get();
        int written = ingestion.runForecastJob(issued);

        // Một request gộp 34 tâm tỉnh, 10 biến, 48 giờ tới + các giờ đã qua của hôm nay.
        assertThat(STUB.openMeteoHourlyCalls.get()).isEqualTo(calls + 1);
        Map<String, String> form = STUB.lastHourlyForm;
        assertThat(form.get("latitude").split(",")).hasSize(34);
        assertThat(form.get("longitude").split(",")).hasSize(34);
        assertThat(form.get("hourly")).isEqualTo(String.join(",", OpenMeteoClient.HOURLY_VARIABLES));
        assertThat(form.get("forecast_hours")).isEqualTo("48");
        assertThat(form.get("timezone")).isEqualTo("Asia/Ho_Chi_Minh");
        assertThat(form.get("cell_selection")).isEqualTo("land");
        int past = Integer.parseInt(form.get("past_hours"));
        assertThat(past).isBetween(0, 23);
        pointsPerRegion = past + 48;
        assertThat(written).isEqualTo(34 * pointsPerRegion);
        assertThat(coll.countDocuments(new Document("issuedAt", Date.from(issued)))).isEqualTo(34L * pointsPerRegion);

        Document first = coll.find(new Document("regionCode", "01").append("issuedAt", Date.from(issued)))
                .sort(new Document("forecastTime", 1)).first();
        assertThat(first.keySet()).containsExactlyInAnyOrder("_id", "regionCode", "forecastTime", "issuedAt", "sourceType",
                "sourceCode", "metrics", "createdAt");
        assertThat(first.getString("sourceType")).isEqualTo("EXTERNAL_API");
        assertThat(first.getString("sourceCode")).isEqualTo("OPEN_METEO");
        assertThat(first.getDate("createdAt")).isNotNull();
        // past_hours = giờ hiện tại: mốc đầu là 00:00 giờ VN.
        assertThat(first.getDate("forecastTime").toInstant().atZone(VN).getHour()).isZero();
        Document metrics = first.get("metrics", Document.class);
        assertThat(metrics.keySet()).containsExactly("temp", "feelsLike", "humidity", "dewPoint", "windSpeed", "windGusts",
                "precipitation", "precipitationProbability", "visibility", "weatherCode");
        assertThat(metrics.get("weatherCode")).isInstanceOf(Integer.class);
        assertThat(metrics.getDouble("humidity")).isEqualTo(75.0);
        // Mốc cuối của stub không có tầm nhìn: trường bị bỏ, không ghi null.
        Document last = coll.find(new Document("regionCode", "01").append("issuedAt", Date.from(issued)))
                .sort(new Document("forecastTime", -1)).first();
        assertThat(last.get("metrics", Document.class)).doesNotContainKey("visibility");

        // Chạy lại cùng lượt: upsert theo khóa ux_hourly_forecast, không nhân đôi, không đổi gì.
        assertThat(ingestion.runForecastJob(issued)).isZero();
        assertThat(coll.countDocuments(new Document("issuedAt", Date.from(issued)))).isEqualTo(34L * pointsPerRegion);

        Document raw = mongo.getCollection("raw_weather_ingestions")
                .find(new Document("content.job", "PROVINCE_HOURLY_FORECAST")).sort(new Document("createdAt", -1)).first();
        assertThat(raw.getString("status")).isEqualTo("PROCESSED");
        Document summary = raw.get("content", Document.class).get("summary", Document.class);
        assertThat(summary.getInteger("requested")).isEqualTo(34);
        assertThat(summary.getInteger("points")).isEqualTo(34 * pointsPerRegion);
        assertThat(summary.getInteger("upserted")).isZero();
        assertThat(summary.getInteger("rejected")).isZero();
        assertThat(mongo.getCollection("weather_data_sources").find(new Document("_id", "OPEN_METEO")).first()
                .getString("status")).isEqualTo("ACTIVE");
        assertThat(ingestion.latestForecastIssuance()).contains(issued);
    }

    @Test
    @Order(2)
    void forecastJobKeepsTwoLatestIssuancesPerRegion() throws Exception {
        ingestion.runForecastJob(issued.plus(1, ChronoUnit.HOURS));
        ingestion.runForecastJob(issued.plus(2, ChronoUnit.HOURS));
        var coll = mongo.getCollection(HOURLY);
        for (String code : List.of("01", "79", "96")) {
            assertThat(coll.distinct("issuedAt", new Document("regionCode", code), Date.class).into(new ArrayList<>()))
                    .containsExactlyInAnyOrder(Date.from(issued.plus(1, ChronoUnit.HOURS)), Date.from(issued.plus(2, ChronoUnit.HOURS)));
        }
        assertThat(coll.countDocuments(new Document("issuedAt", Date.from(issued)))).isZero();
        long second = coll.countDocuments(new Document("issuedAt", Date.from(issued.plus(1, ChronoUnit.HOURS))));
        long third = coll.countDocuments(new Document("issuedAt", Date.from(issued.plus(2, ChronoUnit.HOURS))));
        assertThat(second).isPositive().isEqualTo(third);
        assertThat(coll.countDocuments()).isEqualTo(second + third);
        Document raw = mongo.getCollection("raw_weather_ingestions")
                .find(new Document("content.job", "PROVINCE_HOURLY_FORECAST")).sort(new Document("createdAt", -1)).first();
        assertThat(raw.get("content", Document.class).get("summary", Document.class).get("removed", Number.class).longValue())
                .isEqualTo(34L * pointsPerRegion);
        assertThat(ingestion.latestForecastIssuance()).contains(issued.plus(2, ChronoUnit.HOURS));

        // Dữ liệu stub không vượt ngưỡng nào.
        mvc.perform(get("/api/v1/map/advisories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.issuedAt").value(TimeUtils.iso(issued.plus(2, ChronoUnit.HOURS))))
                .andExpect(jsonPath("$.data.horizonHours").value(48))
                .andExpect(jsonPath("$.data.items.length()").value(0));
    }

    // ---------------------------------------------------------------- cảnh báo

    @Test
    @Order(3)
    void advisoriesListIsSortedByLevelThenStartAndTranslated() throws Exception {
        seedAdvisoryScenario();
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        ResultActions vi = mvc.perform(get("/api/v1/map/advisories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.issuedAt").value(TimeUtils.iso(issued.plus(3, ChronoUnit.HOURS))))
                .andExpect(jsonPath("$.data.horizonHours").value(48))
                .andExpect(jsonPath("$.data.items.length()").value(5));
        expectItem(vi, 0, "08", "COLD_SEVERE", "DANGER", at(tomorrow, 0), at(tomorrow.plusDays(1), 0), 12.5, "°C",
                "Rét hại, nhiệt độ trung bình ngày 12,5°C");
        expectItem(vi, 1, "56", "STRONG_WIND", "DANGER", at(tomorrow, 9), at(tomorrow, 11), 90.0, "km/h",
                "Gió rất mạnh (cấp 8 trở lên), giật 90 km/h");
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
                .andExpect(jsonPath("$.data.items[1].title").value("Very strong wind (Beaufort 8+), gusts 90 km/h"))
                .andExpect(jsonPath("$.data.items[2].title").value("Extreme heat, high of 39.5°C"))
                .andExpect(jsonPath("$.data.items[3].title").value("Heavy rain, 63 mm in 24 hours"))
                .andExpect(jsonPath("$.data.items[4].title").value("Fog, visibility 800 m"))
                // Tên tỉnh là dữ liệu, giữ tiếng Việt.
                .andExpect(jsonPath("$.data.items[0].regionName").value(name("08")));
    }

    @Test
    @Order(4)
    void regionAdvisoryIncludesCommuteRainForTodayAndTomorrow() throws Exception {
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        JsonNode data = data(mvc.perform(get("/api/v1/map/advisories/79")).andExpect(status().isOk()));
        assertThat(data.path("regionCode").asText()).isEqualTo("79");
        assertThat(data.path("regionName").asText()).isEqualTo(name("79"));
        assertThat(data.path("issuedAt").asText()).isEqualTo(TimeUtils.iso(issued.plus(3, ChronoUnit.HOURS)));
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
        assertThat(quiet.path("issuedAt").asText()).isEqualTo(TimeUtils.iso(issued.plus(2, ChronoUnit.HOURS)));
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

        mvc.perform(get("/api/v1/geo/favorites").header("X-User-Id", NEW_USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions.length()").value(0))
                .andExpect(jsonPath("$.data.commuteWindows.length()").value(2))
                .andExpect(jsonPath("$.data.commuteWindows[0].start").value("07:00"))
                .andExpect(jsonPath("$.data.commuteWindows[0].end").value("09:00"))
                .andExpect(jsonPath("$.data.commuteWindows[1].start").value("17:00"))
                .andExpect(jsonPath("$.data.commuteWindows[1].end").value("19:00"));
        assertThat(mongo.getCollection(PREFS).countDocuments(new Document("_id", NEW_USER))).as("GET không tạo bản ghi").isZero();
        mvc.perform(get("/api/v1/geo/favorites").header("X-User-Id", USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions.length()").value(1))
                .andExpect(jsonPath("$.data.regions[0].regionCode").value("04"))
                .andExpect(jsonPath("$.data.regions[0].advisories.length()").value(0));

        Document hn = mongo.getCollection("region_weather_current").find(new Document("_id", "01")).first()
                .get("metrics", Document.class);
        mvc.perform(json(put("/api/v1/geo/favorites"), "{\"regionCodes\":[\"01\",\"79\",\"01\",\" 48 \"]}").header("X-User-Id", USER))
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

        mvc.perform(get("/api/v1/geo/favorites").header("X-User-Id", USER).header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions[0].advisories[0].title").value("Extreme heat, high of 39.5°C"))
                .andExpect(jsonPath("$.data.regions[2].advisories[0].title").value("Fog, visibility 800 m"));
    }

    @Test
    @Order(8)
    void favoritesValidateRegionCodes() throws Exception {
        List<String> codes = catalog.provinces().stream().map(UnitCatalog.ProvinceInfo::code).toList();
        String eleven = json.writeValueAsString(Map.of("regionCodes", codes.subList(0, 11)));
        mvc.perform(json(put("/api/v1/geo/favorites"), eleven).header("X-User-Id", NEW_USER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("geo.favorites.tooMany"))
                .andExpect(jsonPath("$.message").value("Chỉ lưu được tối đa 10 địa điểm yêu thích"));
        mvc.perform(json(put("/api/v1/geo/favorites"), eleven).header("X-User-Id", NEW_USER).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("You can save at most 10 favourite places"));
        // 10 mã khác nhau + 1 mã trùng: hợp lệ sau khi bỏ trùng.
        List<String> tenAndDuplicate = new ArrayList<>(codes.subList(0, 10));
        tenAndDuplicate.add(codes.get(0));
        mvc.perform(json(put("/api/v1/geo/favorites"), json.writeValueAsString(Map.of("regionCodes", tenAndDuplicate)))
                        .header("X-User-Id", NEW_USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions.length()").value(10));
        for (String bad : List.of("99", "00070")) {
            mvc.perform(json(put("/api/v1/geo/favorites"), "{\"regionCodes\":[\"01\",\"" + bad + "\"]}").header("X-User-Id", NEW_USER))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("geo.favorites.region.invalid"))
                    .andExpect(jsonPath("$.message").value("Mã tỉnh/thành phố không hợp lệ: " + bad));
        }
        mvc.perform(json(put("/api/v1/geo/favorites"), "{}").header("X-User-Id", NEW_USER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors.regionCodes").exists());
        mvc.perform(json(put("/api/v1/geo/favorites"), "{\"regionCodes\":[\" \"]}").header("X-User-Id", NEW_USER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors['regionCodes[0]']").exists());
        // Danh sách rỗng: xóa hết địa điểm yêu thích.
        mvc.perform(json(put("/api/v1/geo/favorites"), "{\"regionCodes\":[]}").header("X-User-Id", NEW_USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regions.length()").value(0));
        assertThat(mongo.getCollection(PREFS).find(new Document("_id", NEW_USER)).first().getList("watchedRegionCodes", String.class))
                .isEmpty();
    }

    @Test
    @Order(9)
    void favoritesSaveCommuteWindowsUsedByRegionAdvisory() throws Exception {
        mvc.perform(json(put("/api/v1/geo/favorites/commute"), "{\"windows\":[{\"start\":\"07:30\",\"end\":\"08:30\"}]}")
                        .header("X-User-Id", USER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.commuteWindows.length()").value(1))
                .andExpect(jsonPath("$.data.commuteWindows[0].start").value("07:30"))
                .andExpect(jsonPath("$.data.commuteWindows[0].end").value("08:30"))
                .andExpect(jsonPath("$.data.regions.length()").value(3));
        Document doc = mongo.getCollection(PREFS).find(new Document("_id", USER)).first();
        assertThat(doc.getList("commuteWindows", Document.class)).containsExactly(new Document("start", "07:30").append("end", "08:30"));
        assertThat(doc.getList("watchedRegionCodes", String.class)).containsExactly("01", "79", "48");
        assertThat(doc.getString("tempUnit")).isEqualTo("F");

        // Không truyền commute: dùng khung đã lưu của người dùng (X-User-Id); tham số commute vẫn được ưu tiên.
        JsonNode mine = data(mvc.perform(get("/api/v1/map/advisories/79").header("X-User-Id", USER)).andExpect(status().isOk()));
        assertThat(mine.path("commute").findValuesAsText("start")).containsOnly("07:30");
        JsonNode morning = commute(mine.path("commute"), "TOMORROW", "07:30");
        assertThat(morning.path("precipitationSum").asDouble()).isEqualTo(1.5);
        assertThat(morning.path("verdict").asText()).isEqualTo("RAIN");
        assertThat(morning.path("message").asText()).isEqualTo("07:30–08:30: 70% khả năng mưa, khoảng 1,5 mm");
        JsonNode param = data(mvc.perform(get("/api/v1/map/advisories/79").param("commute", "17:00-19:00").header("X-User-Id", USER))
                .andExpect(status().isOk()));
        assertThat(param.path("commute").findValuesAsText("start")).containsOnly("17:00");

        for (String bad : List.of("{\"windows\":[]}",
                "{\"windows\":[{\"start\":\"09:00\",\"end\":\"08:00\"}]}",
                "{\"windows\":[{\"start\":\"06:00\",\"end\":\"07:00\"},{\"start\":\"07:00\",\"end\":\"08:00\"},"
                        + "{\"start\":\"17:00\",\"end\":\"18:00\"},{\"start\":\"18:00\",\"end\":\"19:00\"}]}")) {
            mvc.perform(json(put("/api/v1/geo/favorites/commute"), bad).header("X-User-Id", USER))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("advisory.commute.invalid"));
        }
        mvc.perform(json(put("/api/v1/geo/favorites/commute"), "{\"windows\":[{\"start\":\"7:30\",\"end\":\"08:30\"}]}")
                        .header("X-User-Id", USER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors['windows[0].start']").value("Giờ phải có dạng HH:mm (00:00 đến 23:59)"));
        mvc.perform(json(put("/api/v1/geo/favorites/commute"), "{}").header("X-User-Id", USER).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.windows").value("A list of time windows (windows) is required"));
        // Lần ghi lỗi không làm đổi khung đã lưu.
        assertThat(mongo.getCollection(PREFS).find(new Document("_id", USER)).first().getList("commuteWindows", Document.class))
                .hasSize(1);
    }

    // ---------------------------------------------------------------- dữ liệu thử

    /**
     * Lượt phát hành mới hơn (issued + 3 giờ) cho 5 tỉnh, mỗi tỉnh một kịch bản vào ngày mai (giờ VN): 01 nắng nóng đặc biệt
     * gay gắt, 08 rét hại, 56 gió cấp 8, 79 mưa lớn + mưa giờ đi làm buổi sáng, 48 nồm ẩm rồi sương mù.
     */
    private void seedAdvisoryScenario() {
        Instant at = issued.plus(3, ChronoUnit.HOURS);
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        seed("01", at, (t, m) -> {
            if (t.toLocalDate().equals(tomorrow)) {
                switch (t.getHour()) {
                    case 12 -> m.put("temp", 36.0);
                    case 13 -> m.put("temp", 37.5);
                    case 14 -> m.put("temp", 39.5);
                    case 15 -> m.put("temp", 38.0);
                    default -> {
                    }
                }
            }
        });
        seed("08", at, (t, m) -> {
            if (t.toLocalDate().equals(tomorrow)) {
                m.put("temp", 12.5);
                m.put("dewPoint", 7.0);
            }
        });
        seed("56", at, (t, m) -> {
            if (t.equals(tomorrow.atTime(9, 0))) {
                m.put("windSpeed", 65.0);
                m.put("windGusts", 90.0);
            } else if (t.equals(tomorrow.atTime(10, 0))) {
                m.put("windSpeed", 45.0);
                m.put("windGusts", 70.0);
            }
        });
        seed("79", at, (t, m) -> {
            if (!t.toLocalDate().equals(tomorrow)) {
                return;
            }
            int h = t.getHour();
            if (h == 8 || h == 9) {
                m.put("precipitationProbability", 70.0);
                m.put("precipitation", 1.5);
            } else if (h == 11) {
                m.put("precipitationProbability", 45.0);
            } else if (h >= 13 && h <= 16) {
                m.put("precipitationProbability", 90.0);
                m.put("precipitation", 15.0);
            }
        });
        seed("48", at, (t, m) -> {
            if (!t.toLocalDate().equals(tomorrow)) {
                return;
            }
            int h = t.getHour();
            if (h >= 1 && h <= 4) {
                m.put("humidity", 95.0);
                m.put("temp", 22.0);
                m.put("dewPoint", 21.0);
            } else if (h == 5 || h == 6) {
                m.put("humidity", 85.0);
                m.put("visibility", 800.0);
            }
        });
        advisoryService.refresh();
    }

    /** Một lượt phát hành từ 00:00 hôm nay tới hết 48 giờ tới; chỉ số nền không vượt ngưỡng nào. */
    private void seed(String region, Instant issuedAt, BiConsumer<LocalDateTime, Document> tweak) {
        ZonedDateTime midnight = LocalDate.now(VN).atStartOfDay(VN);
        int hours = (int) Duration.between(midnight.toInstant(), Instant.now()).toHours() + 50;
        List<Document> docs = new ArrayList<>();
        for (int h = 0; h < hours; h++) {
            ZonedDateTime t = midnight.plusHours(h);
            Document m = new Document("temp", 28.0).append("feelsLike", 31.0).append("humidity", 70.0).append("dewPoint", 20.0)
                    .append("windSpeed", 10.0).append("windGusts", 20.0).append("precipitation", 0.0)
                    .append("precipitationProbability", 10.0).append("visibility", 20000.0).append("weatherCode", 1);
            tweak.accept(t.toLocalDateTime(), m);
            docs.add(new Document("regionCode", region).append("forecastTime", Date.from(t.toInstant()))
                    .append("issuedAt", Date.from(issuedAt)).append("metrics", m).append("sourceType", "EXTERNAL_API")
                    .append("sourceCode", "OPEN_METEO").append("createdAt", new Date()));
        }
        mongo.getCollection(HOURLY).insertMany(docs);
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
