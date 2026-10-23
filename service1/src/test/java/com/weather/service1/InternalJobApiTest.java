package com.weather.service1;

import com.weather.security.config.JwtProperties;
import com.weather.security.jwt.JwtTokenProvider;
import com.weather.service1.component.DataSourceGuard;
import com.weather.service1.component.IngestionRecorder;
import com.weather.service1.model.WeatherDataSource;
import com.weather.service1.support.AbstractIntegrationTest;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Job đồng bộ nội bộ (/internal/jobs, chỉ ADMIN theo access token) và trạng thái nguồn dữ liệu: liệt kê job theo nguồn, chạy tay
 * một lượt trong cooldown (executor được thay bằng mock: không gọi nguồn ngoài thật), nguồn lạ -> 404; job không bao giờ đổi
 * nguồn INACTIVE sang trạng thái khác.
 */
class InternalJobApiTest extends AbstractIntegrationTest {

    private static final String URL = "/internal/jobs";

    @MockBean(name = "weatherTaskExecutor")
    private ThreadPoolTaskExecutor executor;

    @Autowired
    private IngestionRecorder recorder;

    @Autowired
    private DataSourceGuard guard;

    @Value("${jwt.secret}")
    private String secret;

    @Test
    void requiresAdminToken() throws Exception {
        mvc.perform(get(URL))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.unauthorized"));
        // Header định danh do client tự gửi không được tin.
        mvc.perform(post(URL + "/GDACS/run").header("X-User-Id", "x").header("X-User-Roles", "ADMIN"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(URL).header(AUTHORIZATION, bearer("job-user", "USER", "RESEARCHER")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"));
        mvc.perform(post(URL + "/GDACS/run").header(AUTHORIZATION, expiredAdmin()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("auth.token.expired"));
    }

    @Test
    void listsJobsPerSource() throws Exception {
        mvc.perform(get(URL).header(AUTHORIZATION, bearer("job-admin", "ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(6))
                .andExpect(jsonPath("$.data[*].jobName").value(containsInAnyOrder("PROVINCE_CURRENT", "GRID_FORECAST",
                        "MARINE_FORECAST", "FLOOD_DISCHARGE", "FLOOD_THRESHOLDS", "STORM_TRACKS")))
                .andExpect(jsonPath("$.data[*].sourceCode").value(hasItem("OPEN_METEO_MARINE")))
                .andExpect(jsonPath("$.data[?(@.jobName == 'PROVINCE_CURRENT')].sourceCode").value(hasItem("OPEN_METEO")))
                .andExpect(jsonPath("$.data[?(@.jobName == 'PROVINCE_CURRENT')].cron").value(hasItem("0 */15 * * * *")))
                .andExpect(jsonPath("$.data[?(@.jobName == 'STORM_TRACKS')].sourceCode").value(hasItem("GDACS")));
    }

    @Test
    void runQueuesOneManualRunPerCooldown() throws Exception {
        String admin = bearer("job-admin", "ADMIN");
        mvc.perform(post(URL + "/OPEN_METEO_FLOOD/run").header(AUTHORIZATION, admin))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.sourceCode").value("OPEN_METEO_FLOOD"))
                .andExpect(jsonPath("$.data.started").value(true));
        mvc.perform(post(URL + "/OPEN_METEO_FLOOD/run").header(AUTHORIZATION, admin))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.started").value(false));
        verify(executor, times(1)).execute(any(Runnable.class));
        assertThat(mongo.getCollection("job_locks").countDocuments(new Document("job", "OPEN_METEO_FLOOD:MANUAL")))
                .isEqualTo(1);

        for (String unknown : List.of("OPEN_METEO_ARCHIVE", "RAINVIEWER", "gdacs", "KHONG_CO")) {
            mvc.perform(post(URL + "/" + unknown + "/run").header(AUTHORIZATION, admin).header("Accept-Language", "en"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("job.source.unknown"))
                    .andExpect(jsonPath("$.message").value("No sync job for data source " + unknown));
        }
    }

    @Test
    void syncStatusNeverOverridesInactive() {
        String id = "TEST_SRC_" + System.nanoTime();
        Date before = Date.from(Instant.parse("2026-01-01T00:00:00Z"));
        mongo.getCollection("weather_data_sources").insertOne(new Document("_id", id).append("name", "Nguồn thử")
                .append("type", "EXTERNAL_API").append("connectionMethod", "REST").append("status", "INACTIVE")
                .append("lastSyncAt", before).append("createdAt", before).append("updatedAt", before));
        assertThat(guard.isInactive(id)).isTrue();

        recorder.markSource(source(id), true);
        Document inactive = mongo.getCollection("weather_data_sources").find(new Document("_id", id)).first();
        assertThat(inactive.getString("status")).isEqualTo("INACTIVE");
        assertThat(inactive.getDate("lastSyncAt")).isAfter(before);
        recorder.markSource(source(id), false);
        assertThat(mongo.getCollection("weather_data_sources").find(new Document("_id", id)).first().getString("status"))
                .isEqualTo("INACTIVE");

        // Nguồn chưa có bản ghi: tạo mới với trạng thái của lượt; sau đó ERROR / ACTIVE đổi bình thường.
        String fresh = id + "_NEW";
        recorder.markSource(source(fresh), false);
        Document created = mongo.getCollection("weather_data_sources").find(new Document("_id", fresh)).first();
        assertThat(created.getString("status")).isEqualTo("ERROR");
        assertThat(created.getString("name")).isEqualTo("Nguồn thử");
        assertThat(created.get("lastSyncAt")).isNull();
        recorder.markSource(source(fresh), true);
        assertThat(mongo.getCollection("weather_data_sources").find(new Document("_id", fresh)).first().getString("status"))
                .isEqualTo("ACTIVE");
        assertThat(guard.isInactive(fresh)).isFalse();
        assertThat(guard.isInactive("KHONG_TON_TAI")).isFalse();
    }

    private static WeatherDataSource source(String id) {
        return WeatherDataSource.builder().id(id).name("Nguồn thử").type("EXTERNAL_API").connectionMethod("REST")
                .endpointUrl("https://example.com").coverageArea("Toàn cầu").createdAt(Instant.now()).build();
    }

    /** Access token ADMIN đúng chữ ký nhưng đã hết hạn 60 giây trước. */
    private String expiredAdmin() {
        JwtProperties props = new JwtProperties();
        props.setSecret(secret);
        props.setAccessTokenExpiration(-60);
        return "Bearer " + new JwtTokenProvider(props).generateAccessToken("job-admin", "a@example.com", "Admin",
                List.of("ADMIN"));
    }
}
