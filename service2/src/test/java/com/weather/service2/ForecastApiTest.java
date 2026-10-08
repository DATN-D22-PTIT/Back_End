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

    @Test
    void hourly_tra_du_truong_moi_dung_don_vi() throws Exception {
        String tomorrow = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1).toString();
        // Mốc 10:00 ngày mai của StubServer (h = 10): nhiệt độ 22, điểm sương 17 -> chân mây 625 m, CAPE 2000 -> MODERATE.
        mvc.perform(get("/api/v1/forecast/hourly")
                        .param("locationId", GeoSeed.PROVINCE).param("date", tomorrow))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[10].time").value(tomorrow + "T10:00:00+07:00"))
                .andExpect(jsonPath("$.data.items[10].temperature").value(22.0))
                .andExpect(jsonPath("$.data.items[10].pressure").value(1017.0))
                .andExpect(jsonPath("$.data.items[10].surfacePressure").value(1010.0))
                .andExpect(jsonPath("$.data.items[10].precipitationMm").value(0.6))
                .andExpect(jsonPath("$.data.items[10].rainMm").value(0.4))
                .andExpect(jsonPath("$.data.items[10].showersMm").value(0.2))
                .andExpect(jsonPath("$.data.items[10].snowfallCm").value(0.0))
                .andExpect(jsonPath("$.data.items[10].dewPoint").value(17.0))
                .andExpect(jsonPath("$.data.items[10].wetBulb").value(17.5))
                .andExpect(jsonPath("$.data.items[10].cloudCoverLow").value(30.0))
                .andExpect(jsonPath("$.data.items[10].cloudCoverMid").value(20.0))
                .andExpect(jsonPath("$.data.items[10].cloudCoverHigh").value(10.0))
                .andExpect(jsonPath("$.data.items[10].cloudBase").value(625.0))
                .andExpect(jsonPath("$.data.items[10].windSpeed").value(4.5))
                .andExpect(jsonPath("$.data.items[10].windGusts").value(9.0))
                .andExpect(jsonPath("$.data.items[10].windSpeed100m").value(6.5))
                .andExpect(jsonPath("$.data.items[10].windDirection100m").value(95.0))
                .andExpect(jsonPath("$.data.items[10].cape").value(2000.0))
                .andExpect(jsonPath("$.data.items[10].liftedIndex").value(-1.0))
                .andExpect(jsonPath("$.data.items[10].convectiveInhibition").value(12.0))
                .andExpect(jsonPath("$.data.items[10].thunderRisk").value("MODERATE"))
                .andExpect(jsonPath("$.data.items[0].thunderRisk").value("NONE"))
                .andExpect(jsonPath("$.data.items[23].thunderRisk").value("VERY_HIGH"))
                .andExpect(jsonPath("$.data.items[10].freezingLevelHeight").value(4800.0))
                .andExpect(jsonPath("$.data.items[10].boundaryLayerHeight").value(650.0))
                .andExpect(jsonPath("$.data.items[10].precipitableWater").value(45.5))
                .andExpect(jsonPath("$.data.items[10].uvIndex").value(4.0))
                .andExpect(jsonPath("$.data.items[10].uvIndexClearSky").value(5.0))
                .andExpect(jsonPath("$.data.items[10].sunshineDuration").value(1800.0))
                .andExpect(jsonPath("$.data.items[10].shortwaveRadiation").value(300.0))
                .andExpect(jsonPath("$.data.items[10].directRadiation").value(200.0))
                .andExpect(jsonPath("$.data.items[10].diffuseRadiation").value(100.0))
                .andExpect(jsonPath("$.data.items[10].et0").value(0.15))
                .andExpect(jsonPath("$.data.items[10].vapourPressureDeficit").value(0.8))
                .andExpect(jsonPath("$.data.items[10].soilTemperature").value(26.5))
                .andExpect(jsonPath("$.data.items[10].soilMoisture").value(0.31))
                .andExpect(jsonPath("$.data.items[10].soilMoistureDeep").value(0.33))
                .andExpect(jsonPath("$.data.items[10].visibility").value(9000.0))
                .andExpect(jsonPath("$.data.items[10].isDay").value(true))
                .andExpect(jsonPath("$.data.items[3].isDay").value(false));
    }

    @Test
    void daily_tra_chi_so_api_tong_hop_gio_va_mat_trang() throws Exception {
        String tomorrow = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(1).toString();
        mvc.perform(get("/api/v1/forecast/daily")
                        .param("locationId", GeoSeed.PROVINCE).param("days", "7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[1].date").value(tomorrow))
                .andExpect(jsonPath("$.data.items[1].tempMax").value(31.0))
                .andExpect(jsonPath("$.data.items[1].tempMin").value(19.0))
                .andExpect(jsonPath("$.data.items[1].tempMean").value(25.0))
                .andExpect(jsonPath("$.data.items[1].feelsLikeMax").value(33.0))
                .andExpect(jsonPath("$.data.items[1].feelsLikeMin").value(22.0))
                .andExpect(jsonPath("$.data.items[1].precipitationProbability").value(0.55))
                .andExpect(jsonPath("$.data.items[1].precipitationSum").value(3.0))
                .andExpect(jsonPath("$.data.items[1].rainSum").value(2.0))
                .andExpect(jsonPath("$.data.items[1].showersSum").value(1.0))
                .andExpect(jsonPath("$.data.items[1].snowfallSum").value(0.0))
                .andExpect(jsonPath("$.data.items[1].precipitationHours").value(5.0))
                .andExpect(jsonPath("$.data.items[1].windSpeedMax").value(8.0))
                .andExpect(jsonPath("$.data.items[1].windGustsMax").value(12.5))
                .andExpect(jsonPath("$.data.items[1].uvIndexMax").value(7.0))
                .andExpect(jsonPath("$.data.items[1].uvIndexClearSkyMax").value(8.0))
                .andExpect(jsonPath("$.data.items[1].sunrise").value(tomorrow + "T05:49:00+07:00"))
                .andExpect(jsonPath("$.data.items[1].sunset").value(tomorrow + "T17:39:00+07:00"))
                .andExpect(jsonPath("$.data.items[1].daylightDuration").value(42608.75))
                .andExpect(jsonPath("$.data.items[1].sunshineDuration").value(30000.0))
                .andExpect(jsonPath("$.data.items[1].shortwaveRadiationSum").value(18.5))
                .andExpect(jsonPath("$.data.items[1].et0Sum").value(3.6))
                // Tổng hợp từ 24 giờ của ngày: độ ẩm 60..83, gió 2..7,75 m/s, áp suất mực biển 1012..1023,5.
                .andExpect(jsonPath("$.data.items[1].humidityAvg").value(71.5))
                .andExpect(jsonPath("$.data.items[1].humidityMin").value(60.0))
                .andExpect(jsonPath("$.data.items[1].humidityMax").value(83.0))
                .andExpect(jsonPath("$.data.items[1].windSpeedAvg").value(4.88))
                .andExpect(jsonPath("$.data.items[1].dewPointMean").value(18.5))
                .andExpect(jsonPath("$.data.items[1].pressureMean").value(1017.8))
                .andExpect(jsonPath("$.data.items[1].pressureMin").value(1012.0))
                .andExpect(jsonPath("$.data.items[1].cloudCoverMean").value(50.0))
                .andExpect(jsonPath("$.data.items[1].visibilityMin").value(7700.0))
                .andExpect(jsonPath("$.data.items[1].capeMax").value(4600.0))
                .andExpect(jsonPath("$.data.items[1].thunderRisk").value("VERY_HIGH"))
                .andExpect(jsonPath("$.data.items[1].moon.phase").isNumber())
                .andExpect(jsonPath("$.data.items[1].moon.illumination").isNumber())
                .andExpect(jsonPath("$.data.items[1].moon.key").isNotEmpty());
    }
}
