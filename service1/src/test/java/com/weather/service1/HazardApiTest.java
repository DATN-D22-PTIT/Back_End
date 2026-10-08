package com.weather.service1;

import com.weather.service1.config.AppProperties;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.service.FloodService;
import com.weather.service1.service.MarineService;
import com.weather.service1.service.StormService;
import com.weather.service1.support.AbstractIntegrationTest;
import com.weather.service1.support.HazardStub;
import com.weather.service1.util.TimeUtils;
import org.bson.Document;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.lessThan;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Biển (Open-Meteo Marine), bão (GDACS), lũ sông (Open-Meteo Flood / GloFAS) và cảnh báo ROUGH_SEA / STORM / FLOOD, nguồn ngoài
 * là {@link HazardStub}. Bước cuối xóa dữ liệu đã ghi để các test cảnh báo dùng chung DB không bị ảnh hưởng.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class HazardApiTest extends AbstractIntegrationTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    MarineService marineService;
    @Autowired
    StormService stormService;
    @Autowired
    FloodService floodService;
    @Autowired
    AdvisoryService advisoryService;
    @Autowired
    AppProperties props;

    // ---------------------------------------------------------------- biển

    @Test
    @Order(1)
    void marineJobAndApi() throws Exception {
        assertThat(marineService.runRefreshJob()).isEqualTo(29);
        assertThat(mongo.getCollection("marine_forecasts").countDocuments()).isEqualTo(29);
        assertThat(STUB.lastMarineForm.get("hourly").split(",")).hasSize(11);
        assertThat(STUB.lastMarineForm.get("daily").split(",")).hasSize(3);
        assertThat(STUB.lastMarineForm).containsEntry("forecast_days", "7");
        Document source = mongo.getCollection("weather_data_sources").find(new Document("_id", "OPEN_METEO_MARINE")).first();
        assertThat(source.getString("status")).isEqualTo("ACTIVE");

        String current = TimeUtils.iso(Instant.now().truncatedTo(ChronoUnit.HOURS));
        mvc.perform(get("/api/v1/map/marine"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("Open-Meteo Marine"))
                .andExpect(jsonPath("$.data.generatedAt").value(endsWith("+07:00")))
                .andExpect(jsonPath("$.data.points.length()").value(29))
                .andExpect(jsonPath("$.data.points[0].id").value("coast-22"))
                .andExpect(jsonPath("$.data.points[0].name").value("Quảng Ninh"))
                .andExpect(jsonPath("$.data.points[0].provinceCode").value("22"))
                .andExpect(jsonPath("$.data.points[0].kind").value("COAST"))
                .andExpect(jsonPath("$.data.points[0].lat").value(20.85))
                .andExpect(jsonPath("$.data.points[0].time").value(current))
                .andExpect(jsonPath("$.data.points[0].waveHeight").value(0.6))
                .andExpect(jsonPath("$.data.points[0].waveDirection").value(95.0))
                .andExpect(jsonPath("$.data.points[0].wavePeriod").value(5.5))
                .andExpect(jsonPath("$.data.points[0].windWaveHeight").value(0.3))
                .andExpect(jsonPath("$.data.points[0].swellWaveHeight").value(0.4))
                .andExpect(jsonPath("$.data.points[0].swellWaveDirection").value(100.0))
                .andExpect(jsonPath("$.data.points[0].swellWavePeriod").value(7.0))
                .andExpect(jsonPath("$.data.points[0].seaSurfaceTemperature").value(28.5))
                // Dòng chảy 3,6 km/h -> 1 m/s.
                .andExpect(jsonPath("$.data.points[0].currentVelocity").value(1.0))
                .andExpect(jsonPath("$.data.points[0].currentDirection").value(200.0))
                .andExpect(jsonPath("$.data.points[0].seaLevel").value(0.35))
                .andExpect(jsonPath("$.data.points[0].seaState").value("SLIGHT"))
                .andExpect(jsonPath("$.data.points[0].warning").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.points[?(@.id == 'hoang-sa')].name").value(hasItem("Quần đảo Hoàng Sa")))
                .andExpect(jsonPath("$.data.points[?(@.id == 'hoang-sa')].provinceCode").value(hasItem("48")))
                .andExpect(jsonPath("$.data.points[?(@.id == 'east-sea-north')].provinceCode").value(hasItem(org.hamcrest.Matchers.nullValue())));
        mvc.perform(get("/api/v1/map/marine").header("Accept-Language", "en"))
                .andExpect(jsonPath("$.data.points[?(@.id == 'truong-sa')].name").value(hasItem("Trường Sa Archipelago")))
                .andExpect(jsonPath("$.data.points[?(@.id == 'east-sea-central')].name").value(hasItem("Central East Sea")));

        mvc.perform(get("/api/v1/map/marine/coast-46").param("hours", "12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.point.id").value("coast-46"))
                .andExpect(jsonPath("$.data.point.name").value("Huế"))
                .andExpect(jsonPath("$.data.point.kind").value("COAST"))
                .andExpect(jsonPath("$.data.hourly.length()").value(12))
                .andExpect(jsonPath("$.data.hourly[0].time").value(current))
                .andExpect(jsonPath("$.data.hourly[0].seaState").value("SLIGHT"))
                .andExpect(jsonPath("$.data.hourly[3].waveHeight").value(3.0))
                .andExpect(jsonPath("$.data.hourly[3].seaState").value("ROUGH"))
                .andExpect(jsonPath("$.data.hourly[3].warning").value("WARNING"))
                .andExpect(jsonPath("$.data.hourly[5].waveHeight").value(4.5))
                .andExpect(jsonPath("$.data.hourly[5].seaState").value("VERY_ROUGH"))
                .andExpect(jsonPath("$.data.hourly[5].warning").value("DANGER"))
                .andExpect(jsonPath("$.data.daily.length()").value(7))
                .andExpect(jsonPath("$.data.daily[0].date").value(LocalDate.now(VN).toString()))
                .andExpect(jsonPath("$.data.daily[0].waveHeightMax").value(4.5))
                .andExpect(jsonPath("$.data.daily[0].waveDirectionDominant").value(95.0))
                .andExpect(jsonPath("$.data.daily[0].wavePeriodMax").value(6.5));
        mvc.perform(get("/api/v1/map/marine/hoang-sa"))
                .andExpect(jsonPath("$.data.hourly.length()").value(lessThanOrEqual(72)))
                .andExpect(jsonPath("$.data.point.kind").value("SEA"));
        mvc.perform(get("/api/v1/map/marine/coast-46").param("hours", "0"))
                .andExpect(jsonPath("$.data.hourly.length()").value(1));
        mvc.perform(get("/api/v1/map/marine/khong-co"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("marine.point.notFound"));

        mvc.perform(get("/api/v1/map/marine/nearest").param("province", "46").param("hours", "6"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.point.id").value("coast-46"))
                .andExpect(jsonPath("$.data.hourly.length()").value(6));
        // Tỉnh không giáp biển: data null.
        mvc.perform(get("/api/v1/map/marine/nearest").param("province", "01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());
        mvc.perform(get("/api/v1/map/marine/nearest").param("province", "99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("boundary.province.notFound"));
    }

    // ---------------------------------------------------------------- bão

    @Test
    @Order(2)
    void stormJobAndApi() throws Exception {
        int trackCalls = STUB.gdacsTrackCalls.get();
        assertThat(stormService.runRefreshJob()).isEqualTo(2);
        assertThat(STUB.lastGdacsQuery).containsEntry("eventlist", "TC").containsEntry("alertlevel", "Green;Orange;Red");
        // Đang hoạt động + đã tan 2 ngày trước + ngoài hộp (tải rồi bỏ); tan 20 ngày trước bị lọc trước khi tải.
        assertThat(STUB.gdacsTrackCalls.get()).isEqualTo(trackCalls + 3);
        assertThat(mongo.getCollection("tropical_cyclones").countDocuments()).isEqualTo(2);

        Instant now = HazardStub.activeNow();
        mvc.perform(get("/api/v1/map/storms"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("GDACS (EC-JRC/UN)"))
                .andExpect(jsonPath("$.data.generatedAt").value(endsWith("+07:00")))
                .andExpect(jsonPath("$.data.storms.length()").value(2))
                .andExpect(jsonPath("$.data.storms[0].id").value(HazardStub.ACTIVE_ID))
                .andExpect(jsonPath("$.data.storms[0].name").value("TESTSTORM"))
                .andExpect(jsonPath("$.data.storms[0].alertLevel").value("ORANGE"))
                .andExpect(jsonPath("$.data.storms[0].active").value(true))
                .andExpect(jsonPath("$.data.storms[0].category").value("VERY_SEVERE_STORM"))
                .andExpect(jsonPath("$.data.storms[0].maxWindKmh").value(120.0))
                .andExpect(jsonPath("$.data.storms[0].affectsVietnam").value(true))
                .andExpect(jsonPath("$.data.storms[0].nearestDistanceKm").value(lessThan(30.0)))
                .andExpect(jsonPath("$.data.storms[0].startedAt").value(TimeUtils.iso(now.minus(3, ChronoUnit.DAYS))))
                .andExpect(jsonPath("$.data.storms[0].updatedAt").value(TimeUtils.iso(now)))
                .andExpect(jsonPath("$.data.storms[0].position.time").value(TimeUtils.iso(now)))
                .andExpect(jsonPath("$.data.storms[0].position.lat").value(16.0))
                .andExpect(jsonPath("$.data.storms[0].position.lon").value(113.0))
                .andExpect(jsonPath("$.data.storms[0].position.windKmh").value(120.0))
                .andExpect(jsonPath("$.data.storms[0].position.category").value("VERY_SEVERE_STORM"))
                .andExpect(jsonPath("$.data.storms[0].track.length()").value(8))
                .andExpect(jsonPath("$.data.storms[0].track[0].forecast").value(false))
                .andExpect(jsonPath("$.data.storms[0].track[3].forecast").value(false))
                .andExpect(jsonPath("$.data.storms[0].track[4].forecast").value(true))
                .andExpect(jsonPath("$.data.storms[0].track[5].category").value("VERY_SEVERE_STORM"))
                .andExpect(jsonPath("$.data.storms[0].track[7].category").value("STORM"))
                .andExpect(jsonPath("$.data.storms[0].track[0].distanceKm").doesNotExist())
                .andExpect(jsonPath("$.data.storms[0].cone.type").value("Polygon"))
                .andExpect(jsonPath("$.data.storms[1].id").value(HazardStub.ENDED_ID))
                .andExpect(jsonPath("$.data.storms[1].active").value(false))
                .andExpect(jsonPath("$.data.storms[1].affectsVietnam").value(false))
                .andExpect(jsonPath("$.data.storms[1].category").value("STORM"))
                .andExpect(jsonPath("$.data.storms[1].cone").value(org.hamcrest.Matchers.nullValue()));
        // Bão đã tan 2 ngày trước nằm ngoài days=1.
        mvc.perform(get("/api/v1/map/storms").param("days", "1"))
                .andExpect(jsonPath("$.data.storms.length()").value(1));
        mvc.perform(get("/api/v1/map/storms/" + HazardStub.ACTIVE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(HazardStub.ACTIVE_ID))
                .andExpect(jsonPath("$.data.track.length()").value(8));
        mvc.perform(get("/api/v1/map/storms/123").header("Accept-Language", "en"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("storm.notFound"))
                .andExpect(jsonPath("$.message").value("Storm 123 not found"));

        // Lượt GDACS không đổi: không tải lại đường đi đã lưu (chỉ tải lại sự kiện ngoài hộp chưa lưu).
        int before = STUB.gdacsTrackCalls.get();
        assertThat(stormService.runRefreshJob()).isEqualTo(2);
        assertThat(STUB.gdacsTrackCalls.get()).isEqualTo(before + 1);
        // GDACS không còn sự kiện nào (204): bão đang theo dõi chuyển active = false.
        STUB.gdacsEmpty = true;
        try {
            assertThat(stormService.runRefreshJob()).isZero();
            assertThat(stormService.activeStorms()).isEmpty();
        } finally {
            STUB.gdacsEmpty = false;
        }
        assertThat(stormService.runRefreshJob()).isEqualTo(2);
        assertThat(stormService.activeStorms()).hasSize(1);
    }

    // ---------------------------------------------------------------- lũ sông

    @Test
    @Order(3)
    void floodJobsAndApi() throws Exception {
        assertThat(floodService.runRefreshJob()).isEqualTo(23);
        assertThat(STUB.lastFloodQuery).containsEntry("past_days", "7").containsEntry("forecast_days", "30")
                .containsEntry("daily", "river_discharge,river_discharge_max,river_discharge_min");
        assertThat(mongo.getCollection("river_stations").countDocuments()).isEqualTo(23);
        assertThat(mongo.getCollection("river_discharge").countDocuments()).isEqualTo(23);

        // Mỗi lượt ngưỡng chỉ threshold-batch trạm (mặc định 1).
        int history = STUB.floodHistoryCalls.get();
        assertThat(floodService.runThresholdJob()).isEqualTo(1);
        assertThat(STUB.floodHistoryCalls.get()).isEqualTo(history + 1);
        LocalDate end = LocalDate.now(VN).minusDays(1);
        assertThat(STUB.lastFloodQuery).containsEntry("start_date", end.minusYears(3).plusDays(1).toString())
                .containsEntry("end_date", end.toString()).containsEntry("daily", "river_discharge");
        int batch = props.getFlood().getThresholdBatch();
        props.getFlood().setThresholdBatch(50);
        try {
            assertThat(floodService.runThresholdJob()).isEqualTo(22);
            // Đủ ngưỡng: không gọi thêm.
            assertThat(floodService.runThresholdJob()).isZero();
        } finally {
            props.getFlood().setThresholdBatch(batch);
        }
        assertThat(STUB.floodHistoryCalls.get()).isEqualTo(history + 23);
        Document hn = mongo.getCollection("river_stations").find(new Document("_id", "hong-ha-noi")).first();
        Document t = hn.get("thresholds", Document.class);
        assertThat(t.getDouble("p50")).isBetween(140.0, 160.0);
        assertThat(t.getDouble("p90")).isBetween(180.0, 195.0);
        assertThat(t.getDouble("p98")).isBetween(t.getDouble("p90"), 200.0);
        assertThat(t.getInteger("days")).isGreaterThanOrEqualTo(1095);
        assertThat(hn.get("location", Document.class).get("coordinates")).asList().containsExactly(105.875, 20.875);

        LocalDate today = LocalDate.now(VN);
        mvc.perform(get("/api/v1/map/floods"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("Open-Meteo (GloFAS)"))
                .andExpect(jsonPath("$.data.generatedAt").value(endsWith("+07:00")))
                .andExpect(jsonPath("$.data.stations.length()").value(23))
                .andExpect(jsonPath("$.data.stations[0].id").value("hong-ha-noi"))
                .andExpect(jsonPath("$.data.stations[0].name").value("Hà Nội"))
                .andExpect(jsonPath("$.data.stations[0].river").value("Hồng"))
                .andExpect(jsonPath("$.data.stations[0].provinceCode").value("01"))
                .andExpect(jsonPath("$.data.stations[0].lat").value(20.875))
                .andExpect(jsonPath("$.data.stations[0].lon").value(105.875))
                .andExpect(jsonPath("$.data.stations[0].today.date").value(today.toString()))
                .andExpect(jsonPath("$.data.stations[0].today.discharge").value(120.0))
                .andExpect(jsonPath("$.data.stations[0].level").value("NORMAL"))
                .andExpect(jsonPath("$.data.stations[0].peak.date").value(today.plusDays(2).toString()))
                .andExpect(jsonPath("$.data.stations[0].peak.discharge").value(300.0))
                .andExpect(jsonPath("$.data.stations[0].peak.level").value("VERY_HIGH"))
                .andExpect(jsonPath("$.data.stations[0].thresholds.p90").value(greaterThanOrEqualTo(180.0)))
                .andExpect(jsonPath("$.data.stations[1].level").value("NORMAL"))
                .andExpect(jsonPath("$.data.stations[1].peak.level").value("NORMAL"));
        mvc.perform(get("/api/v1/map/floods/hong-ha-noi").param("days", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.station.id").value("hong-ha-noi"))
                .andExpect(jsonPath("$.data.station.level").value("NORMAL"))
                .andExpect(jsonPath("$.data.station.thresholds.p98").value(lessThan(200.0)))
                .andExpect(jsonPath("$.data.station.today").doesNotExist())
                .andExpect(jsonPath("$.data.daily.length()").value(17))
                .andExpect(jsonPath("$.data.daily[0].date").value(today.minusDays(7).toString()))
                .andExpect(jsonPath("$.data.daily[0].forecast").value(false))
                .andExpect(jsonPath("$.data.daily[0].dischargeMax").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.data.daily[7].date").value(today.toString()))
                .andExpect(jsonPath("$.data.daily[7].forecast").value(true))
                .andExpect(jsonPath("$.data.daily[7].discharge").value(120.0))
                .andExpect(jsonPath("$.data.daily[7].dischargeMax").value(144.0))
                .andExpect(jsonPath("$.data.daily[7].dischargeMin").value(96.0));
        mvc.perform(get("/api/v1/map/floods/khong-co"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("flood.station.notFound"));
    }

    // ---------------------------------------------------------------- cảnh báo biển động / bão / lũ

    @Test
    @Order(4)
    void hazardAdvisories() throws Exception {
        advisoryService.refresh();
        mvc.perform(get("/api/v1/map/advisories/46"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.type == 'ROUGH_SEA')].level").value(hasItem("DANGER")))
                .andExpect(jsonPath("$.data.items[?(@.type == 'ROUGH_SEA')].peakValue").value(hasItem(4.5)))
                .andExpect(jsonPath("$.data.items[?(@.type == 'ROUGH_SEA')].unit").value(hasItem("m")))
                .andExpect(jsonPath("$.data.items[?(@.type == 'ROUGH_SEA')].title").value(hasItem("Biển động mạnh, sóng cao 4,5 m")))
                .andExpect(jsonPath("$.data.items[?(@.type == 'STORM')].level").value(hasItem("DANGER")));
        mvc.perform(get("/api/v1/map/advisories/48").header("Accept-Language", "en"))
                .andExpect(jsonPath("$.data.items[?(@.type == 'STORM')].peakValue").value(hasItem(140.0)))
                .andExpect(jsonPath("$.data.items[?(@.type == 'STORM')].unit").value(hasItem("km/h")))
                .andExpect(jsonPath("$.data.items[?(@.type == 'STORM')].title")
                        .value(hasItem("Tropical storm / depression directly affecting the area, winds 140 km/h")));
        mvc.perform(get("/api/v1/map/advisories/01"))
                .andExpect(jsonPath("$.data.items[?(@.type == 'FLOOD')].level").value(hasItem("DANGER")))
                .andExpect(jsonPath("$.data.items[?(@.type == 'FLOOD')].peakValue").value(hasItem(300.0)))
                .andExpect(jsonPath("$.data.items[?(@.type == 'FLOOD')].unit").value(hasItem("m³/s")))
                .andExpect(jsonPath("$.data.items[?(@.type == 'FLOOD')].from").value(hasItem(TimeUtils.iso(
                        LocalDate.now(VN).plusDays(1).atStartOfDay(VN).toInstant()))))
                .andExpect(jsonPath("$.data.items[?(@.type == 'STORM')]").isEmpty());
        mvc.perform(get("/api/v1/map/advisories"))
                .andExpect(jsonPath("$.data.items[?(@.type == 'STORM' && @.regionCode == '48')]").exists())
                .andExpect(jsonPath("$.data.items[?(@.type == 'ROUGH_SEA' && @.regionCode == '46')]").exists())
                .andExpect(jsonPath("$.data.items[?(@.type == 'FLOOD' && @.regionCode == '01')]").exists())
                .andExpect(jsonPath("$.data.items[?(@.type == 'ROUGH_SEA' && @.regionCode == '22')]").doesNotExist());
    }

    @Test
    @Order(99)
    void cleanUp() {
        for (String c : new String[]{"marine_forecasts", "tropical_cyclones", "river_stations", "river_discharge"}) {
            mongo.getCollection(c).deleteMany(new Document());
        }
        advisoryService.refresh();
    }

    private static org.hamcrest.Matcher<Integer> lessThanOrEqual(int max) {
        return org.hamcrest.Matchers.lessThanOrEqualTo(max);
    }
}
