package com.weather.service2;

import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UC2.5. Cache TTL = 0 (cùng bộ thuộc tính với StaleFallbackTest nên dùng chung context) để mỗi test dựng lại đối chiếu.
 * Dự báo hôm nay của StubServer: áp suất mực biển trung bình 1017,75 hPa.
 */
@TestPropertySource(properties = {
        "app.forecast.hourly-cache-ttl=0s",
        "app.forecast.daily-cache-ttl=0s",
        "app.forecast.compare-cache-ttl=0s"
})
class CompareApiTest extends AbstractIntegrationTest {

    @BeforeEach
    void seed() {
        STUB.fail = false;
        GeoSeed.seed(mongo);
        mongo.getCollection("observed_weather_history").deleteMany(new Document());
    }

    /** 3 giờ quan trắc hôm qua; metricsVersion null = bản ghi phiên bản 1 (áp suất mặt đất). */
    private void seedYesterday(double pressure, Integer metricsVersion) {
        LocalDate yesterday = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh")).minusDays(1);
        for (int h = 0; h < 3; h++) {
            ZonedDateTime time = yesterday.atTime(h, 0).atZone(ZoneId.of("Asia/Ho_Chi_Minh"));
            Document metrics = new Document("temp", 24.0 + h)
                    .append("humidity", 80.0)
                    .append("precipitation", 0.5)
                    .append("windSpeed", 3.0)
                    .append("windDirection", 90.0)
                    .append("pressure", pressure)
                    .append("cloudCover", 50.0)
                    .append("weatherCode", 3)
                    .append("isDay", true);
            Document meta = new Document("regionCode", GeoSeed.PROVINCE)
                    .append("granularity", "HOURLY")
                    .append("sourceCode", "OPEN_METEO");
            Document doc = new Document("observedAt", Date.from(time.toInstant()))
                    .append("meta", meta)
                    .append("metrics", metrics);
            if (metricsVersion != null) {
                doc.append("metricsVersion", metricsVersion);
            }
            mongo.getCollection("observed_weather_history").insertOne(doc);
        }
    }

    @Test
    void compare_co_du_lieu_tra_available_true_va_metrics() throws Exception {
        seedYesterday(1009.0, 2);
        mvc.perform(get("/api/v1/forecast/compare-yesterday").param("locationId", GeoSeed.PROVINCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(true))
                .andExpect(jsonPath("$.data.todayBasis").value("FORECAST"))
                .andExpect(jsonPath("$.data.metrics.length()").value(7))
                .andExpect(jsonPath("$.data.metrics[0].metric").value("TEMP_AVG"))
                .andExpect(jsonPath("$.data.metrics[0].trend").isNotEmpty())
                .andExpect(jsonPath("$.data.metrics[6].metric").value("PRESSURE_AVG"))
                .andExpect(jsonPath("$.data.metrics[6].yesterday").value(1009.0))
                .andExpect(jsonPath("$.data.metrics[6].today").value(1017.75))
                .andExpect(jsonPath("$.data.metrics[6].trend").value("UP"));
    }

    @Test
    void quan_trac_phien_ban_cu_ap_suat_mat_dat_khong_dem_so_ap_suat() throws Exception {
        seedYesterday(850.0, null);
        mvc.perform(get("/api/v1/forecast/compare-yesterday").param("locationId", GeoSeed.PROVINCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(true))
                .andExpect(jsonPath("$.data.metrics[0].yesterday").value(25.0))
                .andExpect(jsonPath("$.data.metrics[6].metric").value("PRESSURE_AVG"))
                .andExpect(jsonPath("$.data.metrics[6].yesterday").value(nullValue()))
                .andExpect(jsonPath("$.data.metrics[6].today").value(1017.75))
                .andExpect(jsonPath("$.data.metrics[6].delta").value(nullValue()))
                .andExpect(jsonPath("$.data.metrics[6].trend").value(nullValue()));
    }
}
