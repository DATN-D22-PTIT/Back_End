package com.weather.service1;

import com.weather.service1.cache.GeoCache;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.model.AirQualityPoint;
import com.weather.service1.model.AirQualitySeries;
import com.weather.service1.support.AbstractIntegrationTest;
import com.weather.service1.util.TimeUtils;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/v1/map/air-quality/{regionCode}: Open-Meteo Air Quality (stub, xem {@link com.weather.service1.support.StubServer})
 * tại tâm tỉnh, mức US AQI dịch vi / en, cache theo tỉnh, bản cũ khi nguồn lỗi, 404 / 503.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AirQualityApiTest extends AbstractIntegrationTest {

    private static final String URL = "/api/v1/map/air-quality/";

    @Autowired
    UnitCatalog catalog;
    @Autowired
    GeoCache cache;

    @Test
    @Order(1)
    void currentAndHourlyAirQualityWithVietnameseLabels() throws Exception {
        int calls = STUB.airQualityCalls.get();
        Instant hour = currentHour();
        ResultActions r = mvc.perform(get(URL + "01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.regionCode").value("01"))
                .andExpect(jsonPath("$.data.regionName").value(name("01")))
                .andExpect(jsonPath("$.data.source").value("Open-Meteo (CAMS)"))
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.generatedAt").value(endsWith("+07:00")))
                .andExpect(jsonPath("$.data.current.time").value(TimeUtils.iso(hour)))
                .andExpect(jsonPath("$.data.current.aqi").value(87))
                .andExpect(jsonPath("$.data.current.level").value("MODERATE"))
                .andExpect(jsonPath("$.data.current.levelLabel").value("Trung bình"))
                .andExpect(jsonPath("$.data.current.dominantPollutant").value("pm2_5"))
                .andExpect(jsonPath("$.data.current.pm25").value(28.4))
                .andExpect(jsonPath("$.data.current.pm10").value(41.0))
                .andExpect(jsonPath("$.data.current.o3").value(52.1))
                .andExpect(jsonPath("$.data.current.no2").value(18.3))
                .andExpect(jsonPath("$.data.current.so2").value(6.2))
                .andExpect(jsonPath("$.data.current.co").value(410.0))
                .andExpect(jsonPath("$.data.current.dust").value(3.1))
                .andExpect(jsonPath("$.data.current.uvIndex").value(0.0))
                // Mặc định 24 giờ từ giờ hiện tại.
                .andExpect(jsonPath("$.data.hourly.length()").value(24))
                .andExpect(jsonPath("$.data.hourly[0].time").value(TimeUtils.iso(hour)))
                .andExpect(jsonPath("$.data.hourly[23].time").value(TimeUtils.iso(hour.plus(23, ChronoUnit.HOURS))))
                .andExpect(jsonPath("$.data.hourly[1].pm25").value(28.4))
                .andExpect(jsonPath("$.data.hourly[1].pm10").value(41.0))
                .andExpect(jsonPath("$.data.hourly[1].o3").value(52.1))
                .andExpect(jsonPath("$.data.hourly[1].uvIndex").value(4.35));
        // Hai phía của mọi ngưỡng (50/51, 100/101, 150/151, 200/201, 300/301).
        String[] levels = {"MODERATE", "GOOD", "MODERATE", "MODERATE", "UNHEALTHY_SENSITIVE", "UNHEALTHY_SENSITIVE",
                "UNHEALTHY", "UNHEALTHY", "VERY_UNHEALTHY", "VERY_UNHEALTHY", "HAZARDOUS", "HAZARDOUS", "GOOD"};
        int[] aqi = {87, 50, 51, 100, 101, 150, 151, 200, 201, 300, 301, 500, 42};
        for (int i = 0; i < levels.length; i++) {
            r.andExpect(jsonPath("$.data.hourly[" + i + "].aqi").value(aqi[i]))
                    .andExpect(jsonPath("$.data.hourly[" + i + "].level").value(levels[i]));
        }

        // Một lời gọi tại tâm tỉnh (cùng điểm với thời tiết hiện tại), múi giờ app.weather.timezone, max-hours + 1 giờ.
        assertThat(STUB.airQualityCalls.get()).isEqualTo(calls + 1);
        UnitCatalog.ProvinceInfo hn = catalog.province("01").orElseThrow();
        assertThat(STUB.lastAirQualityQuery)
                .containsEntry("latitude", String.valueOf(hn.lat()))
                .containsEntry("longitude", String.valueOf(hn.lon()))
                .containsEntry("timezone", "Asia/Ho_Chi_Minh")
                .containsEntry("forecast_hours", "73");
        assertThat(STUB.lastAirQualityQuery.get("hourly").split(",")).contains("us_aqi", "pm2_5", "pm10", "ozone",
                "nitrogen_dioxide", "sulphur_dioxide", "carbon_monoxide", "dust", "uv_index", "us_aqi_pm2_5", "us_aqi_ozone");
    }

    @Test
    @Order(2)
    void englishLabelsServedFromCache() throws Exception {
        int calls = STUB.airQualityCalls.get();
        mvc.perform(get(URL + "01").param("hours", "3").header("Accept-Language", "en"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.current.level").value("MODERATE"))
                .andExpect(jsonPath("$.data.current.levelLabel").value("Moderate"))
                .andExpect(jsonPath("$.data.hourly.length()").value(3));
        assertThat(STUB.airQualityCalls.get()).isEqualTo(calls);
    }

    @Test
    @Order(3)
    void hoursAreClampedAndEmptyHoursDropped() throws Exception {
        int calls = STUB.airQualityCalls.get();
        // Nguồn trả 73 giờ, 2 giờ cuối toàn null (ngoài khung CAMS) bị bỏ -> tối đa 71.
        mvc.perform(get(URL + "79").param("hours", "500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hourly.length()").value(71))
                // Miền Nam trong stub: chỉ số O₃ cao nhất.
                .andExpect(jsonPath("$.data.current.dominantPollutant").value("ozone"));
        mvc.perform(get(URL + "79").param("hours", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.hourly.length()").value(1));
        mvc.perform(get(URL + "79").param("hours", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.param.invalid"));
        assertThat(STUB.airQualityCalls.get()).isEqualTo(calls + 1);
    }

    @Test
    @Order(4)
    void unknownRegionIsNotFound() throws Exception {
        int calls = STUB.airQualityCalls.get();
        mvc.perform(get(URL + "99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("boundary.province.notFound"))
                .andExpect(jsonPath("$.message").value("Không tìm thấy tỉnh/thành phố 99"));
        mvc.perform(get(URL + "99").header("Accept-Language", "en"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message").value("Province/city 99 not found"));
        assertThat(STUB.airQualityCalls.get()).isEqualTo(calls);
    }

    @Test
    @Order(5)
    void upstreamDownServesStaleCopy() throws Exception {
        Instant hour = currentHour();
        Instant fetchedAt = Instant.now().minus(2, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
        List<AirQualityPoint> points = new ArrayList<>();
        for (int h = -2; h <= 30; h++) {
            points.add(new AirQualityPoint(hour.plus(h, ChronoUnit.HOURS), 120, "pm10", 35.0, 160.0, 40.0, 20.0, 5.0,
                    300.0, 12.0, 2.0));
        }
        // Bản cũ hơn cache-ttl (30 phút) còn trong cache.
        cache.putJson("air-quality", "04", new AirQualitySeries("04", fetchedAt, points), Duration.ofHours(6));
        STUB.airQualityDown = true;
        try {
            int calls = STUB.airQualityCalls.get();
            mvc.perform(get(URL + "04").param("hours", "6"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.regionCode").value("04"))
                    .andExpect(jsonPath("$.data.stale").value(true))
                    .andExpect(jsonPath("$.data.generatedAt").value(TimeUtils.iso(fetchedAt)))
                    .andExpect(jsonPath("$.data.current.time").value(TimeUtils.iso(hour)))
                    .andExpect(jsonPath("$.data.current.aqi").value(120))
                    .andExpect(jsonPath("$.data.current.level").value("UNHEALTHY_SENSITIVE"))
                    .andExpect(jsonPath("$.data.current.levelLabel").value("Không tốt cho nhóm nhạy cảm"))
                    .andExpect(jsonPath("$.data.current.dominantPollutant").value("pm10"))
                    .andExpect(jsonPath("$.data.current.pm10").value(160.0))
                    .andExpect(jsonPath("$.data.hourly.length()").value(6))
                    .andExpect(jsonPath("$.data.hourly[0].time").value(TimeUtils.iso(hour)));
            assertThat(STUB.airQualityCalls.get()).isEqualTo(calls + 1);

            // Trong app.air-quality.retry-after-failure: không gọi lại nguồn, vẫn trả bản cũ.
            mvc.perform(get(URL + "04").header("Accept-Language", "en"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stale").value(true))
                    .andExpect(jsonPath("$.data.current.levelLabel").value("Unhealthy for sensitive groups"));
            assertThat(STUB.airQualityCalls.get()).isEqualTo(calls + 1);
        } finally {
            STUB.airQualityDown = false;
        }
    }

    @Test
    @Order(6)
    void upstreamDownWithoutCacheIsServiceUnavailable() throws Exception {
        STUB.airQualityDown = true;
        try {
            int calls = STUB.airQualityCalls.get();
            mvc.perform(get(URL + "08"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.code").value("airQuality.unavailable"))
                    .andExpect(jsonPath("$.message").value("Chưa lấy được dữ liệu chất lượng không khí, vui lòng thử lại sau"));
            assertThat(STUB.airQualityCalls.get()).isEqualTo(calls + 1);
            mvc.perform(get(URL + "08").header("Accept-Language", "en"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("airQuality.unavailable"))
                    .andExpect(jsonPath("$.message").value("Air quality data is not available right now, please try again later"));
            // Không gọi lại nguồn trong app.air-quality.retry-after-failure.
            assertThat(STUB.airQualityCalls.get()).isEqualTo(calls + 1);
        } finally {
            STUB.airQualityDown = false;
        }
    }

    private static Instant currentHour() {
        return Instant.now().truncatedTo(ChronoUnit.HOURS);
    }

    private String name(String code) {
        return catalog.province(code).orElseThrow().name();
    }
}
