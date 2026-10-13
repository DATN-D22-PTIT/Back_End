package com.weather.service2;

import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Cửa sổ làm mới theo cấp vùng: tỉnh (mã 2 chữ số) dùng refresh-window (ở đây 0: luôn gọi lại), xã / phường (mã 5 chữ số)
 * dùng commune-refresh-window (6 giờ). Dự báo thuộc phiên bản bộ chỉ số cũ bị nạp lại ngay dù còn trong cửa sổ.
 */
@TestPropertySource(properties = {
        "app.forecast.refresh-window=0s",
        "app.forecast.commune-refresh-window=6h"
})
class ForecastRefreshWindowTest extends AbstractIntegrationTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @BeforeEach
    void seed() {
        STUB.fail = false;
        GeoSeed.seed(mongo);
        mongo.getCollection("hourly_forecasts").deleteMany(new Document());
        mongo.getCollection("daily_forecasts").deleteMany(new Document());
    }

    @Test
    void xa_dung_cua_so_rieng_tinh_goi_lai_moi_luot() throws Exception {
        int before = STUB.forecastCalls.get();
        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.COMMUNE).param("hours", "2"))
                    .andExpect(status().isOk());
        }
        assertThat(STUB.forecastCalls.get() - before).isEqualTo(1);

        for (int i = 0; i < 2; i++) {
            mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.PROVINCE).param("hours", "2"))
                    .andExpect(status().isOk());
        }
        assertThat(STUB.forecastCalls.get() - before).isEqualTo(3);
    }

    @Test
    void du_bao_phien_ban_cu_bi_nap_lai_ngay() throws Exception {
        // Lượt phát hành vừa xong nhưng thuộc phiên bản 1 (không có metricsVersion, pressure là áp suất mặt đất).
        Instant now = Instant.now();
        Instant hour = now.truncatedTo(ChronoUnit.HOURS);
        mongo.getCollection("hourly_forecasts").insertOne(new Document("regionCode", GeoSeed.COMMUNE)
                .append("forecastTime", Date.from(hour))
                .append("issuedAt", Date.from(now))
                .append("metrics", new Document("temp", 20.0).append("pressure", 1010.0))
                .append("sourceType", "EXTERNAL_API")
                .append("sourceCode", "OPEN_METEO")
                .append("createdAt", Date.from(now)));
        int before = STUB.forecastCalls.get();

        String tomorrow = LocalDate.now(VN).plusDays(1).toString();
        mvc.perform(get("/api/v1/forecast/hourly").param("locationId", GeoSeed.COMMUNE).param("date", tomorrow))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(24))
                .andExpect(jsonPath("$.data.items[0].pressure").value(1012.0))
                .andExpect(jsonPath("$.data.items[0].surfacePressure").value(1010.0));
        assertThat(STUB.forecastCalls.get() - before).isEqualTo(1);
        assertThat(mongo.getCollection("hourly_forecasts")
                .countDocuments(new Document("regionCode", GeoSeed.COMMUNE).append("metricsVersion", null))).isZero();
    }
}
