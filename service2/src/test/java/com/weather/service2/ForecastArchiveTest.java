package com.weather.service2;

import com.weather.service2.component.ForecastRefreshTracker;
import com.weather.service2.config.AppProperties;
import com.weather.service2.config.MongoIndexInitializer;
import com.weather.service2.model.ForecastArchive;
import com.weather.service2.repository.ForecastArchiveRepository;
import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.bson.Document;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Lưu forecast_archive khi nạp dự báo tỉnh (không cho xã), upsert idempotent, lượt cũ bị thay (không còn hai lượt), nhật ký nạp
 * gộp theo cửa sổ, ảnh chụp chỉ đọc nguồn Open-Meteo, index TTL tùy chọn của forecast_archive.
 */
class ForecastArchiveTest extends AbstractIntegrationTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private ForecastArchiveRepository archiveRepository;

    @Autowired
    private ForecastRefreshTracker tracker;

    @Autowired
    private AppProperties props;

    @BeforeEach
    void seed() {
        STUB.fail = false;
        GeoSeed.seed(mongo);
        for (String c : List.of("forecast_archive", "hourly_forecasts", "daily_forecasts", "raw_weather_ingestions")) {
            mongo.getCollection(c).deleteMany(new Document());
        }
        // Bỏ các lượt nạp của test khác còn trong cửa sổ đang mở.
        tracker.flush(Instant.now());
        mongo.getCollection("raw_weather_ingestions").deleteMany(new Document());
    }

    @AfterEach
    void reset() {
        STUB.fail = false;
    }

    @Test
    void nap_du_bao_tinh_ghi_forecast_archive_dung_hop_dong() throws Exception {
        mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.PROVINCE).param("hours", "2"))
                .andExpect(status().isOk());

        List<Document> docs = mongo.getCollection("forecast_archive").find().into(new ArrayList<>());
        assertThat(docs).hasSize(1);
        Document a = docs.get(0);
        Instant issuedAt = a.getDate("issuedAt").toInstant();
        assertThat(a.getString("regionCode")).isEqualTo(GeoSeed.PROVINCE);
        assertThat(a.getString("sourceType")).isEqualTo("EXTERNAL_API");
        assertThat(a.getString("sourceCode")).isEqualTo("OPEN_METEO");
        assertThat(a.getInteger("stepHours")).isEqualTo(1);
        assertThat(a.getInteger("leadHours")).isEqualTo(72);
        assertThat(a.getInteger("metricsVersion")).isEqualTo(2);
        assertThat(a.getDate("createdAt")).isNotNull();
        Instant start = a.getDate("startTime").toInstant();
        assertThat(start).isEqualTo(issuedAt.truncatedTo(ChronoUnit.HOURS));
        // issuedAt trùng lượt phát hành trong hourly_forecasts.
        assertThat(mongo.getCollection("hourly_forecasts").countDocuments(new Document("issuedAt", Date.from(issuedAt))))
                .isGreaterThan(0);

        Document series = a.get("series", Document.class);
        for (String k : List.of("temp", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover", "dewPoint",
                "windDirection", "windGusts", "weatherCode")) {
            assertThat(series.getList(k, Object.class)).as(k).hasSize(72);
        }
        // StubServer: chỉ số giờ i tính từ 00:00 hôm nay (giờ VN); nhiệt độ 20 + i % 8, độ ẩm 60 + i % 24, mưa 0,6, mã 61.
        long i0 = Duration.between(LocalDate.now(VN).atStartOfDay(VN).toInstant(), start).toHours();
        assertThat(series.getList("temp", Double.class).get(0)).isEqualTo(20.0 + i0 % 8);
        assertThat(series.getList("humidity", Double.class).get(1)).isEqualTo(60.0 + (i0 + 1) % 24);
        assertThat(series.getList("precipitation", Double.class).get(5)).isEqualTo(0.6);
        assertThat(series.getList("windGusts", Double.class).get(0)).isEqualTo(9.0);
        assertThat(series.getList("weatherCode", Integer.class).get(0)).isEqualTo(61);
    }

    @Test
    void xa_phuong_khong_luu_archive() throws Exception {
        mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.COMMUNE).param("hours", "2"))
                .andExpect(status().isOk());
        assertThat(mongo.getCollection("forecast_archive").countDocuments()).isZero();
    }

    @Test
    void upsert_archive_idempotent_theo_region_issued() {
        Instant issuedAt = Instant.parse("2026-10-20T03:15:00Z");
        Instant created = Instant.parse("2026-10-20T03:15:01Z");
        ForecastArchive.Series series = new ForecastArchive.Series(List.of(25.0), List.of(80.0), List.of(0.0),
                List.of(2.0), List.of(1010.0), List.of(40.0), List.of(20.0), List.of(90.0), List.of(5.0), List.of(3));
        ForecastArchive doc = ForecastArchive.builder().regionCode("79").issuedAt(issuedAt).sourceType("EXTERNAL_API")
                .sourceCode("OPEN_METEO").startTime(issuedAt.truncatedTo(ChronoUnit.HOURS)).stepHours(1).leadHours(1)
                .series(series).metricsVersion(2).createdAt(created).build();
        archiveRepository.upsert(doc);
        doc.setCreatedAt(created.plusSeconds(60));
        archiveRepository.upsert(doc);

        assertThat(mongo.getCollection("forecast_archive").countDocuments(new Document("regionCode", "79"))).isEqualTo(1);
        Optional<ForecastArchive> saved = archiveRepository.findByRegionCodeAndIssuedAt("79", issuedAt);
        assertThat(saved).isPresent();
        assertThat(saved.get().getCreatedAt()).isEqualTo(created);
        assertThat(saved.get().getSeries().temp()).containsExactly(25.0);
        assertThat(saved.get().getSeries().weatherCode()).containsExactly(3);
    }

    @Test
    void luot_moi_thay_luot_cu_chi_con_mot_issue() throws Exception {
        Instant old = Instant.now().minus(Duration.ofDays(1)).truncatedTo(ChronoUnit.MILLIS);
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS).plus(Duration.ofHours(30));
        mongo.getCollection("hourly_forecasts").insertOne(new Document("regionCode", GeoSeed.PROVINCE)
                .append("forecastTime", Date.from(hour)).append("issuedAt", Date.from(old))
                .append("metrics", new Document("temp", 5.0)).append("metricsVersion", 2)
                .append("sourceType", "EXTERNAL_API").append("sourceCode", "OPEN_METEO").append("createdAt", Date.from(old)));

        mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.PROVINCE).param("hours", "2"))
                .andExpect(status().isOk());

        List<Date> issues = mongo.getCollection("hourly_forecasts")
                .distinct("issuedAt", new Document("regionCode", GeoSeed.PROVINCE), Date.class).into(new ArrayList<>());
        assertThat(issues).hasSize(1);
        assertThat(issues.get(0).toInstant()).isAfter(old);
        assertThat(mongo.getCollection("daily_forecasts")
                .distinct("issuedAt", new Document("regionCode", GeoSeed.PROVINCE), Date.class).into(new ArrayList<>()))
                .containsExactlyElementsOf(issues);
    }

    @Test
    void anh_chup_chi_doc_du_bao_open_meteo_khong_lan_nguon_ai() throws Exception {
        String tomorrow = LocalDate.now(VN).plusDays(1).toString();
        Instant tenAm = LocalDate.now(VN).plusDays(1).atTime(10, 0).atZone(VN).toInstant();
        Instant future = Instant.now().plus(Duration.ofHours(1));
        // Dự báo của model AI, lượt phát hành mới hơn: không được trộn vào ảnh chụp gắn nhãn OPEN_METEO.
        mongo.getCollection("hourly_forecasts").insertOne(new Document("regionCode", GeoSeed.PROVINCE)
                .append("forecastTime", Date.from(tenAm)).append("issuedAt", Date.from(future))
                .append("metrics", new Document("temp", 99.0)).append("metricsVersion", 2)
                .append("sourceType", "AI_MODEL").append("sourceCode", null).append("modelVersionId", "m1")
                .append("createdAt", Date.from(future)));

        mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.PROVINCE).param("date", tomorrow))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("OPEN_METEO"))
                .andExpect(jsonPath("$.data.items[10].temperature").value(22.0));
        // Lượt nạp Open-Meteo không xóa dự báo của nguồn khác.
        assertThat(mongo.getCollection("hourly_forecasts").countDocuments(new Document("sourceType", "AI_MODEL")))
                .isEqualTo(1);
    }

    @Test
    void nhat_ky_nap_du_bao_gop_mot_ban_moi_cua_so() throws Exception {
        Instant windowStart = Instant.now();
        tracker.flush(windowStart);
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.PROVINCE).param("hours", "2"))
                    .andExpect(status().isOk());
        }
        mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.COMMUNE).param("hours", "2"))
                .andExpect(status().isOk());
        // Chưa tới chu kỳ: chưa có bản ghi nào.
        assertThat(mongo.getCollection("raw_weather_ingestions").countDocuments()).isZero();

        assertThat(tracker.flush(Instant.now())).isTrue();
        List<Document> rows = mongo.getCollection("raw_weather_ingestions").find().into(new ArrayList<>());
        assertThat(rows).hasSize(1);
        Document row = rows.get(0);
        assertThat(row.getString("sourceCode")).isEqualTo("OPEN_METEO");
        assertThat(row.getString("dataType")).isEqualTo("JSON");
        assertThat(row.getString("status")).isEqualTo("PROCESSED");
        assertThat(row.containsKey("regionCode")).isTrue();
        assertThat(row.get("regionCode")).isNull();
        assertThat(row.get("errorMessage")).isNull();
        assertThat(row.getString("dataPath")).isNotBlank();
        assertThat(row.getDate("collectedAt").toInstant()).isEqualTo(windowStart.truncatedTo(ChronoUnit.MILLIS));
        Document content = row.get("content", Document.class);
        assertThat(content.getString("job")).isEqualTo("forecast-refresh");
        assertThat(content.getString("service")).isEqualTo("service2");
        Document summary = content.get("summary", Document.class);
        assertThat(summary.getInteger("refreshes")).isEqualTo(3);
        assertThat(summary.getInteger("failures")).isZero();
        assertThat(summary.getInteger("regions")).isEqualTo(2);
        assertThat(summary.getInteger("archived")).isEqualTo(2);

        // Cửa sổ không có lượt nạp: bỏ qua.
        assertThat(tracker.flush(Instant.now())).isFalse();
        assertThat(mongo.getCollection("raw_weather_ingestions").countDocuments()).isEqualTo(1);
    }

    @Test
    void cua_so_chi_toan_luot_loi_ghi_failed() throws Exception {
        STUB.fail = true;
        mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.PROVINCE).param("hours", "2"))
                .andExpect(status().isOk());
        assertThat(tracker.flush(Instant.now())).isTrue();
        Document row = mongo.getCollection("raw_weather_ingestions").find().first();
        assertThat(row.getString("status")).isEqualTo("FAILED");
        assertThat(row.getString("errorMessage")).startsWith(GeoSeed.PROVINCE + ": ");
        assertThat(row.get("content", Document.class).get("summary", Document.class).getInteger("failures")).isEqualTo(1);
        assertThat(mongo.getCollection("forecast_archive").countDocuments()).isZero();
    }

    @Test
    void ttl_archive_chi_co_khi_cau_hinh_retention() {
        Duration original = props.getForecast().getArchive().getRetention();
        try {
            MongoIndexInitializer initializer = new MongoIndexInitializer(mongo, props);
            props.getForecast().getArchive().setRetention(Duration.ofDays(30));
            initializer.ensureCollectionsAndIndexes();
            assertThat(ttlSeconds("forecast_archive", "ttl_archive_created")).isEqualTo(2_592_000L);

            props.getForecast().getArchive().setRetention(Duration.ofDays(60));
            initializer.ensureCollectionsAndIndexes();
            assertThat(ttlSeconds("forecast_archive", "ttl_archive_created")).isEqualTo(5_184_000L);

            props.getForecast().getArchive().setRetention(null);
            initializer.ensureCollectionsAndIndexes();
            assertThat(ttlSeconds("forecast_archive", "ttl_archive_created")).isNull();
        } finally {
            props.getForecast().getArchive().setRetention(original);
        }
        assertThat(indexNames("forecast_archive")).contains("ux_archive_region_issue", "ix_archive_region_start");
        assertThat(ttlSeconds("user_search_histories", "ttl_search")).isEqualTo(15_552_000L);
        assertThat(ttlSeconds("job_locks", "ttl_job_locks")).isEqualTo(172_800L);
    }

    private Long ttlSeconds(String collection, String index) {
        for (Document idx : mongo.getCollection(collection).listIndexes()) {
            if (index.equals(idx.getString("name"))) {
                Number n = idx.get("expireAfterSeconds", Number.class);
                return n == null ? -1L : n.longValue();
            }
        }
        return null;
    }

    private List<String> indexNames(String collection) {
        List<String> names = new ArrayList<>();
        for (Document idx : mongo.getCollection(collection).listIndexes()) {
            names.add(idx.getString("name"));
        }
        return names;
    }
}
