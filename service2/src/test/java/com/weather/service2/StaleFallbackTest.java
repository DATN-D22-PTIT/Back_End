package com.weather.service2;

import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cache TTL = 0 để mỗi request đọc lại DB, kiểm tra nhánh trả cache cũ khi nguồn lỗi (stale). */
@TestPropertySource(properties = {
        "app.forecast.hourly-cache-ttl=0s",
        "app.forecast.daily-cache-ttl=0s",
        "app.forecast.compare-cache-ttl=0s"
})
class StaleFallbackTest extends AbstractIntegrationTest {

    @BeforeEach
    void seed() {
        STUB.fail = false;
        GeoSeed.seed(mongo);
    }

    @AfterEach
    void reset() {
        STUB.fail = false;
    }

    @Test
    void nguon_loi_van_tra_du_lieu_cu_kem_stale() throws Exception {
        mvc.perform(get("/api/v1/forecast/daily").param("locationId", GeoSeed.PROVINCE).param("days", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(7))
                .andExpect(jsonPath("$.data.meta.stale").value(nullValue()));

        STUB.fail = true;
        Thread.sleep(50);

        mvc.perform(get("/api/v1/forecast/daily").param("locationId", GeoSeed.PROVINCE).param("days", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(7))
                .andExpect(jsonPath("$.data.meta.stale").value(true));
    }
}
