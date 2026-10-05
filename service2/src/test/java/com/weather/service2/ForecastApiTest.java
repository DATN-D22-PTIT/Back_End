package com.weather.service2;

import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC2.3 + UC2.4. */
class ForecastApiTest extends AbstractIntegrationTest {

    @BeforeEach
    void seed() {
        GeoSeed.seed(mongo);
    }

    @Test
    void hourly_tra_dung_so_moc_va_mot_isCurrent() throws Exception {
        mvc.perform(get("/api/v1/forecast/hourly")
                        .param("locationId", GeoSeed.PROVINCE).param("hours", "3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("OPEN_METEO"))
                .andExpect(jsonPath("$.data.items.length()").value(3))
                .andExpect(jsonPath("$.data.items[0].isCurrent").value(true))
                .andExpect(jsonPath("$.data.items[1].isCurrent").value(false))
                .andExpect(jsonPath("$.data.meta.requestedHours").value(3))
                .andExpect(jsonPath("$.data.meta.returnedHours").value(3));
    }

    @Test
    void hourly_qua_gioi_han_tra_400() throws Exception {
        mvc.perform(get("/api/v1/forecast/hourly")
                        .param("locationId", GeoSeed.PROVINCE).param("hours", "999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("forecast.hours.invalid"));
    }

    @Test
    void hourly_dia_diem_khong_ton_tai_tra_404() throws Exception {
        mvc.perform(get("/api/v1/forecast/hourly").param("locationId", "99999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("forecast.location.notFound"));
    }

    @Test
    void daily_7_ngay_tra_7_muc() throws Exception {
        mvc.perform(get("/api/v1/forecast/daily")
                        .param("locationId", GeoSeed.PROVINCE).param("days", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(7))
                .andExpect(jsonPath("$.data.meta.requestedDays").value(7))
                .andExpect(jsonPath("$.data.items[0].condition.code").isNotEmpty())
                .andExpect(jsonPath("$.data.items[0].windDirectionDominant").isNumber());
    }

    @Test
    void daily_so_ngay_khong_hop_le_tra_400() throws Exception {
        mvc.perform(get("/api/v1/forecast/daily")
                        .param("locationId", GeoSeed.PROVINCE).param("days", "5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("forecast.days.invalid"));
    }

    @Test
    void hourly_theo_ngay_cu_the_tra_24_moc() throws Exception {
        String tomorrow = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1).toString();
        mvc.perform(get("/api/v1/forecast/hourly")
                        .param("locationId", GeoSeed.PROVINCE).param("date", tomorrow))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(24))
                .andExpect(jsonPath("$.data.items[0].isCurrent").value(false));
    }

    @Test
    void hourly_ngay_ngoai_tam_tra_400() throws Exception {
        mvc.perform(get("/api/v1/forecast/hourly")
                        .param("locationId", GeoSeed.PROVINCE).param("date", "2020-01-01"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("forecast.date.outOfRange"));
    }
}
