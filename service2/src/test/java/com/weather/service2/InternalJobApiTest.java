package com.weather.service2;

import com.weather.security.jwt.JwtTokenProvider;
import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import com.weather.service2.support.ObservationWindow;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Job đồng bộ nội bộ /internal/jobs (chỉ ADMIN): quyền truy cập, danh sách job, nguồn lạ 404, chạy thủ công 202 với cooldown,
 * lượt chạy thủ công ghi raw_weather_ingestions + gắn meta.sourceCode và không đổi trạng thái INACTIVE của nguồn.
 */
class InternalJobApiTest extends AbstractIntegrationTest {

    private static final String JOBS = "/internal/jobs";
    private static final String RUN = JOBS + "/OPEN_METEO_ARCHIVE/run";

    @Autowired
    private JwtTokenProvider jwt;

    @Value("${jwt.secret}")
    private String secret;

    @Value("${jwt.issuer}")
    private String issuer;

    private String bearer(String role) {
        return "Bearer " + jwt.generateAccessToken("64b0000000000000000000b1", "job@example.com", "Job", List.of(role));
    }

    private String expiredAdmin() {
        Instant past = Instant.now().minusSeconds(3600);
        return "Bearer " + Jwts.builder()
                .setIssuer(issuer)
                .setSubject("64b0000000000000000000b1")
                .claim("roles", List.of("ADMIN"))
                .setIssuedAt(Date.from(past))
                .setExpiration(Date.from(past.plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();
    }

    @BeforeEach
    void seed() {
        STUB.fail = false;
        GeoSeed.seed(mongo);
        for (String c : List.of("job_locks", "raw_weather_ingestions", "weather_data_sources", "observed_weather_history")) {
            mongo.getCollection(c).deleteMany(new Document());
        }
    }

    @Test
    void khong_token_401_user_403_het_han_403() throws Exception {
        mvc.perform(get(JOBS)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.unauthorized"));
        mvc.perform(post(RUN)).andExpect(status().isUnauthorized());
        mvc.perform(get(JOBS).header("Authorization", "Bearer abc.def.ghi")).andExpect(status().isUnauthorized());
        mvc.perform(get(JOBS).header("Authorization", bearer("USER"))).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"));
        mvc.perform(post(RUN).header("Authorization", bearer("RESEARCHER"))).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"));
        mvc.perform(get(JOBS).header("Authorization", expiredAdmin())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("auth.token.expired"));
        assertThat(mongo.getCollection("job_locks").countDocuments()).isZero();
    }

    @Test
    void admin_liet_ke_job_cua_service2() throws Exception {
        mvc.perform(get(JOBS).header("Authorization", bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].sourceCode").value("OPEN_METEO_ARCHIVE"))
                .andExpect(jsonPath("$.data[0].jobName").value("forecast-observation"))
                .andExpect(jsonPath("$.data[0].cron").value("0 20 */6 * * *"));
    }

    @Test
    void nguon_khong_thuoc_service2_tra_404() throws Exception {
        mvc.perform(post(JOBS + "/OPEN_METEO/run").header("Authorization", bearer("ADMIN")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("job.source.unknown"))
                .andExpect(jsonPath("$.message").value("Không có job đồng bộ cho nguồn dữ liệu OPEN_METEO"));
        mvc.perform(post(JOBS + "/FOO/run").header("Authorization", bearer("ADMIN")).header("Accept-Language", "en"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("No sync job for data source FOO"));
    }

    @Test
    void chay_thu_cong_202_cooldown_ghi_nhat_ky_va_giu_inactive() throws Exception {
        Instant oldSync = Instant.parse("2026-01-01T00:00:00Z");
        mongo.getCollection("weather_data_sources").insertOne(new Document("_id", "OPEN_METEO_ARCHIVE")
                .append("name", "Open-Meteo Historical (ERA5)").append("type", "EXTERNAL_API")
                .append("connectionMethod", "REST").append("status", "INACTIVE")
                .append("lastSyncAt", Date.from(oldSync)).append("createdAt", Date.from(oldSync)));
        avoidCooldownSlotBoundary();

        mvc.perform(post(RUN).header("Authorization", bearer("ADMIN")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.sourceCode").value("OPEN_METEO_ARCHIVE"))
                .andExpect(jsonPath("$.data.started").value(true));
        mvc.perform(post(RUN).header("Authorization", bearer("ADMIN")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.started").value(false));

        Document row = awaitIngestion("OPEN_METEO_ARCHIVE");
        assertThat(row.getString("dataType")).isEqualTo("TABLE");
        assertThat(row.getString("status")).isEqualTo("PROCESSED");
        assertThat(row.containsKey("regionCode")).isTrue();
        assertThat(row.get("regionCode")).isNull();
        assertThat(row.containsKey("errorMessage")).isTrue();
        assertThat(row.get("errorMessage")).isNull();
        assertThat(row.getString("dataPath")).startsWith("observed_weather_history HOURLY 1 tỉnh, ");
        assertThat(row.getDate("collectedAt")).isNotNull();
        assertThat(row.getDate("processedAt")).isNotNull();
        Document content = row.get("content", Document.class);
        assertThat(content.getString("job")).isEqualTo("forecast-observation");
        assertThat(content.getString("service")).isEqualTo("service2");
        assertThat(content.get("summary", Document.class).getInteger("hoursWritten")).isEqualTo(ObservationWindow.backfillHours());
        assertThat(mongo.getCollection("raw_weather_ingestions").countDocuments()).isEqualTo(1);

        // Quan trắc mới gắn nguồn OPEN_METEO_ARCHIVE.
        List<String> sources = mongo.getCollection("observed_weather_history")
                .distinct("meta.sourceCode", String.class).into(new ArrayList<>());
        assertThat(sources).containsExactly("OPEN_METEO_ARCHIVE");

        // Nguồn INACTIVE giữ nguyên trạng thái, chỉ cập nhật lastSyncAt.
        Document source = mongo.getCollection("weather_data_sources").find(new Document("_id", "OPEN_METEO_ARCHIVE")).first();
        assertThat(source.getString("status")).isEqualTo("INACTIVE");
        assertThat(source.getDate("lastSyncAt").toInstant()).isAfter(oldSync);
        assertThat(mongo.getCollection("job_locks").countDocuments(new Document("job", "forecast-observation:MANUAL")))
                .isEqualTo(1);
    }

    /** Hai request liên tiếp phải rơi vào cùng một mốc cooldown (2 phút): tránh chạy sát ranh giới mốc. */
    private static void avoidCooldownSlotBoundary() throws InterruptedException {
        long slot = 120_000L;
        long remaining = slot - System.currentTimeMillis() % slot;
        if (remaining < 3_000L) {
            Thread.sleep(remaining + 100L);
        }
    }

    private Document awaitIngestion(String sourceCode) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 20_000L;
        while (System.currentTimeMillis() < deadline) {
            Document row = mongo.getCollection("raw_weather_ingestions").find(new Document("sourceCode", sourceCode)).first();
            if (row != null) {
                return row;
            }
            Thread.sleep(100L);
        }
        throw new AssertionError("Không thấy raw_weather_ingestions của " + sourceCode);
    }
}
