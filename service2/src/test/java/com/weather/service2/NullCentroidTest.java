package com.weather.service2;

import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Vùng thiếu centroid: không gọi Open-Meteo với toạ độ giả (0, 0); trả rỗng kèm NO_DATA / NO_COMPARISON_DATA. */
class NullCentroidTest extends AbstractIntegrationTest {

    private static final String NO_CENTROID = "00007";

    @BeforeEach
    void seed() {
        STUB.fail = false;
        GeoSeed.seed(mongo);
        mongo.getCollection("administrative_boundaries").insertOne(new Document("_id", NO_CENTROID)
                .append("name", "Không Toạ Độ").append("searchName", "khong toa do").append("fullName", "Phường Không Toạ Độ")
                .append("level", "COMMUNE").append("unitType", "Phường").append("parentCode", "99"));
    }

    @Test
    void du_bao_gio_ngay_va_doi_chieu_khong_goi_nguon() throws Exception {
        int before = STUB.forecastCalls.get();
        mvc.perform(get("/api/v1/forecast/hourly").param("locationId", NO_CENTROID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.meta.warnings[0]").value("NO_DATA"));
        mvc.perform(get("/api/v1/forecast/daily").param("locationId", NO_CENTROID).param("days", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.meta.warnings[0]").value("NO_DATA"));
        mvc.perform(get("/api/v1/forecast/compare-yesterday").param("locationId", NO_CENTROID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.meta.warnings[0]").value("NO_COMPARISON_DATA"));
        assertThat(STUB.forecastCalls.get()).isEqualTo(before);
    }
}
