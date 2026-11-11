package com.weather.service2;

import com.weather.service2.support.AbstractIntegrationTest;
import com.weather.service2.support.GeoSeed;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Date;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Lịch sử thời tiết /forecast/history/{hourly,daily}: công khai (khách gọi được), dựng từ observed_weather_history, cùng
 * định dạng dự báo giờ / ngày, xã lùi về quan trắc tỉnh cha, kiểm tra khoảng ngày.
 */
class HistoryApiTest extends AbstractIntegrationTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @BeforeEach
    void seed() {
        GeoSeed.seed(mongo);
        mongo.getCollection("observed_weather_history").deleteMany(new Document());
    }

    /** 24 giờ quan trắc của tỉnh cho ngày {@code date}: nhiệt độ 20 + giờ / 2, mưa 0,5 mm từ 12 giờ, mã 61 (mưa) từ 10 giờ. */
    private void seedDay(LocalDate date, Integer metricsVersion) {
        for (int h = 0; h < 24; h++) {
            ZonedDateTime time = date.atTime(h, 0).atZone(VN);
            Document metrics = new Document("temp", 20.0 + h / 2.0)
                    .append("feelsLike", 21.0 + h / 2.0)
                    .append("humidity", 70.0 + h)
                    .append("precipitation", h >= 12 ? 0.5 : 0.0)
                    .append("rain", h >= 12 ? 0.5 : 0.0)
                    .append("windSpeed", 2.0 + h % 3)
                    .append("windDirection", 90.0)
                    .append("windGusts", 6.0)
                    .append("pressure", 1010.0)
                    .append("cloudCover", 60.0)
                    .append("shortwaveRadiation", 100.0)
                    .append("weatherCode", h >= 10 ? 61 : 3)
                    .append("isDay", h >= 6 && h < 18);
            Document doc = new Document("observedAt", Date.from(time.toInstant()))
                    .append("meta", new Document("regionCode", GeoSeed.PROVINCE).append("granularity", "HOURLY")
                            .append("sourceCode", "OPEN_METEO_ARCHIVE"))
                    .append("metrics", metrics);
            if (metricsVersion != null) {
                doc.append("metricsVersion", metricsVersion);
            }
            mongo.getCollection("observed_weather_history").insertOne(doc);
        }
    }

    private static LocalDate today() {
        return LocalDate.now(VN);
    }

    @Test
    void daily_mac_dinh_7_ngay_ket_thuc_hom_qua_tong_hop_tu_quan_trac() throws Exception {
        seedDay(today().minusDays(1), 2);
        seedDay(today().minusDays(2), 2);
        mvc.perform(get("/api/v1/forecast/history/daily").param("locationId", GeoSeed.PROVINCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("OPEN_METEO_ARCHIVE"))
                .andExpect(jsonPath("$.data.meta.requestedDays").value(7))
                .andExpect(jsonPath("$.data.meta.availableDays").value(2))
                .andExpect(jsonPath("$.data.meta.warnings[0]").value("HISTORY_PARTIAL"))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[1].date").value(today().minusDays(1).toString()))
                .andExpect(jsonPath("$.data.items[1].tempMax").value(31.5))
                .andExpect(jsonPath("$.data.items[1].tempMin").value(20.0))
                .andExpect(jsonPath("$.data.items[1].precipitationSum").value(6.0))
                .andExpect(jsonPath("$.data.items[1].precipitationHours").value(12.0))
                .andExpect(jsonPath("$.data.items[1].windGustsMax").value(6.0))
                .andExpect(jsonPath("$.data.items[1].pressureMean").value(1010.0))
                .andExpect(jsonPath("$.data.items[1].shortwaveRadiationSum").value(8.64))
                .andExpect(jsonPath("$.data.items[1].windDirectionDominant").value(90.0))
                .andExpect(jsonPath("$.data.items[1].condition.code").value("RAIN"))
                .andExpect(jsonPath("$.data.items[1].precipitationProbability").value(nullValue()))
                .andExpect(jsonPath("$.data.items[1].moon.key").isNotEmpty());
    }

    @Test
    void hourly_mac_dinh_ca_ngay_hom_qua_cung_dinh_dang_du_bao_gio() throws Exception {
        seedDay(today().minusDays(1), 2);
        mvc.perform(get("/api/v1/forecast/history/hourly").param("locationId", GeoSeed.PROVINCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(24))
                .andExpect(jsonPath("$.data.meta.requestedHours").value(24))
                .andExpect(jsonPath("$.data.meta.returnedHours").value(24))
                .andExpect(jsonPath("$.data.meta.warnings.length()").value(0))
                .andExpect(jsonPath("$.data.items[0].temperature").value(20.0))
                .andExpect(jsonPath("$.data.items[0].isCurrent").value(false))
                .andExpect(jsonPath("$.data.items[13].precipitationMm").value(0.5))
                .andExpect(jsonPath("$.data.items[0].time").value(today().minusDays(1) + "T00:00:00+07:00"));
    }

    @Test
    void quan_trac_phien_ban_cu_bo_ap_suat_mat_dat() throws Exception {
        seedDay(today().minusDays(1), null);
        mvc.perform(get("/api/v1/forecast/history/hourly").param("locationId", GeoSeed.PROVINCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].pressure").value(nullValue()))
                .andExpect(jsonPath("$.data.items[0].temperature").value(20.0));
    }

    @Test
    void xa_phuong_dung_quan_trac_cua_tinh_cha() throws Exception {
        seedDay(today().minusDays(1), 2);
        mvc.perform(get("/api/v1/forecast/history/daily").param("locationId", GeoSeed.COMMUNE)
                        .param("from", today().minusDays(1).toString()).param("to", today().minusDays(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.locationId").value(GeoSeed.COMMUNE))
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.meta.warnings").value(hasItem("PARENT_REGION_OBSERVATION")))
                .andExpect(jsonPath("$.data.meta.warnings").value(not(hasItem("HISTORY_PARTIAL"))));
    }

    @Test
    void khong_co_quan_trac_tra_no_data() throws Exception {
        mvc.perform(get("/api/v1/forecast/history/daily").param("locationId", GeoSeed.PROVINCE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.meta.warnings[0]").value("NO_DATA"));
    }

    @Test
    void kiem_tra_khoang_ngay() throws Exception {
        mvc.perform(get("/api/v1/forecast/history/daily").param("locationId", GeoSeed.PROVINCE)
                        .param("to", today().plusDays(1).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("forecast.history.range.invalid"));
        mvc.perform(get("/api/v1/forecast/history/daily").param("locationId", GeoSeed.PROVINCE)
                        .param("from", today().minusDays(2).toString()).param("to", today().minusDays(5).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("forecast.history.range.invalid"));
        mvc.perform(get("/api/v1/forecast/history/daily").param("locationId", GeoSeed.PROVINCE)
                        .param("from", today().minusDays(40).toString()).param("to", today().minusDays(1).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("forecast.history.range.tooLarge"));
        mvc.perform(get("/api/v1/forecast/history/hourly").param("locationId", GeoSeed.PROVINCE)
                        .param("from", today().minusDays(8).toString()).param("to", today().minusDays(1).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("forecast.history.range.tooLarge"));
        mvc.perform(get("/api/v1/forecast/history/hourly").param("locationId", GeoSeed.PROVINCE).param("from", "11/10/2026"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("forecast.date.invalid"));
        mvc.perform(get("/api/v1/forecast/history/hourly").param("locationId", "99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("forecast.location.notFound"));
    }
}
