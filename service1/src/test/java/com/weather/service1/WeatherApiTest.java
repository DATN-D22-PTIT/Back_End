package com.weather.service1;

import com.weather.service1.component.UnitCatalog;
import com.weather.service1.support.AbstractIntegrationTest;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.service.GridService;
import com.weather.service1.service.WeatherIngestionService;
import com.weather.service1.service.WeatherSnapshotService;
import com.mongodb.client.model.ReplaceOptions;
import org.bson.Document;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class WeatherApiTest extends AbstractIntegrationTest {

    @Autowired
    WeatherIngestionService ingestion;
    @Autowired
    WeatherSnapshotService snapshots;
    @Autowired
    UnitCatalog catalog;
    @Autowired
    GridService grid;

    @Test
    @Order(1)
    void provinceAndGridJobsWriteMongo() {
        assertThat(ingestion.runProvinceJob()).isEqualTo(36);
        var current = mongo.getCollection("region_weather_current");
        assertThat(current.countDocuments(new Document("_id", new Document("$in", List.of("01", "79", "48", "56"))))).isEqualTo(4);
        assertThat(current.countDocuments(new Document("_id", new Document("$in", List.of("20333", "22736"))))).isEqualTo(2);
        Document hn = current.find(new Document("_id", "01")).first();
        assertThat(hn.getString("sourceCode")).isEqualTo("OPEN_METEO");
        assertThat(hn.get("metrics", Document.class).getDouble("windSpeed")).isEqualTo(18.0);
        assertThat(hn.get("metrics", Document.class).get("feelsLike")).isNotNull();

        int written = ingestion.runGridJob();
        assertThat(written).isEqualTo(grid.points().size());
        assertThat(mongo.getCollection("weather_grid_data").countDocuments()).isEqualTo(grid.points().size());
        // Chạy lại cùng observedAt: không ghi trùng.
        assertThat(ingestion.runGridJob()).isZero();

        var raw = mongo.getCollection("raw_weather_ingestions");
        assertThat(raw.countDocuments(new Document("sourceCode", "OPEN_METEO").append("status", "PROCESSED"))).isGreaterThanOrEqualTo(2);
        Document source = mongo.getCollection("weather_data_sources").find(new Document("_id", "OPEN_METEO")).first();
        assertThat(source.getString("status")).isEqualTo("ACTIVE");
        assertThat(source.getDate("lastSyncAt")).isNotNull();
    }

    @Test
    @Order(2)
    void layerApiWithFreshData() throws Exception {
        seedRegions(Instant.now().minus(10, ChronoUnit.MINUTES));
        mvc.perform(get("/api/v1/map/weather").param("layer", "temp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.layer").value("temp"))
                .andExpect(jsonPath("$.data.unit").value("°C"))
                .andExpect(jsonPath("$.data.metricField").value("temp"))
                .andExpect(jsonPath("$.data.source").value("Open-Meteo"))
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.observedAt").value(endsWith("+07:00")))
                .andExpect(jsonPath("$.data.values.length()").value(34))
                .andExpect(jsonPath("$.data.values[0].code").value("01"))
                .andExpect(jsonPath("$.data.values[0].value").value(30.5))
                .andExpect(jsonPath("$.data.values[0].lat").exists())
                .andExpect(jsonPath("$.data.values[0].u").doesNotExist());
        // Gió 36 km/h (10 m/s) thổi từ hướng đông (90°): u = -10, v = 0.
        mvc.perform(get("/api/v1/map/weather").param("layer", "wind"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit").value("km/h"))
                .andExpect(jsonPath("$.data.values[0].value").value(36.0))
                .andExpect(jsonPath("$.data.values[0].windDirection").value(90.0))
                .andExpect(jsonPath("$.data.values[0].u").value(-10.0))
                .andExpect(jsonPath("$.data.values[0].v").value(org.hamcrest.Matchers.closeTo(0.0, 0.01)));
        mvc.perform(get("/api/v1/map/weather").param("layer", "rain"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.metricField").value("precipitation"))
                .andExpect(jsonPath("$.data.values[0].value").value(1.2))
                .andExpect(jsonPath("$.data.values[0].probability").value(60.0));
        mvc.perform(get("/api/v1/map/weather/all"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.values.length()").value(34))
                .andExpect(jsonPath("$.data.values[0].metrics.temp").value(30.5))
                .andExpect(jsonPath("$.data.values[0].metrics.feelsLike").value(35.0))
                .andExpect(jsonPath("$.data.values[0].metrics.weatherCode").value(3))
                .andExpect(jsonPath("$.data.values[0].metrics.isDay").value(true));
    }

    @Test
    @Order(3)
    void staleFlagWhenDataIsOld() throws Exception {
        seedRegions(Instant.now().minus(2, ChronoUnit.HOURS));
        mvc.perform(get("/api/v1/map/weather").param("layer", "cloud"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stale").value(true))
                .andExpect(jsonPath("$.data.values[0].value").value(55.0));
    }

    @Test
    @Order(4)
    void communeLevelUsesNearestGridPoint() throws Exception {
        int communes = catalog.communesOf("01").size();
        mvc.perform(get("/api/v1/map/weather").param("layer", "temp").param("level", "commune").param("province", "01"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.values.length()").value(communes))
                .andExpect(jsonPath("$.data.stale").value(false));
        // Đặc khu Hoàng Sa dùng điểm biển riêng.
        mvc.perform(get("/api/v1/map/weather").param("layer", "temp").param("level", "commune").param("province", "48"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.values[?(@.code == '20333')]").exists());
        mvc.perform(get("/api/v1/map/weather").param("layer", "temp").param("level", "commune"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/map/weather").param("layer", "temp").param("level", "commune").param("province", "99"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/map/weather").param("layer", "snow"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Order(5)
    void reverseIncludesWeather() throws Exception {
        mvc.perform(get("/api/v1/geo/reverse").param("lat", "21.0287").param("lon", "105.8522"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.weather.temp").exists())
                .andExpect(jsonPath("$.data.weather.observedAt").value(endsWith("+07:00")));
    }

    private void seedRegions(Instant observedAt) {
        var coll = mongo.getCollection("region_weather_current");
        List<String> codes = new ArrayList<>();
        catalog.provinces().forEach(p -> codes.add(p.code()));
        WeatherMetrics m = new WeatherMetrics(30.5, 35.0, 75.0, 55.0, 36.0, 90.0, 50.0, 1.2, 60.0, 3, true);
        for (String code : codes) {
            coll.replaceOne(new Document("_id", code), new Document("_id", code)
                            .append("observedAt", Date.from(observedAt))
                            .append("metrics", (Document) mongo.getConverter().convertToMongoType(m))
                            .append("sourceCode", "OPEN_METEO")
                            .append("updatedAt", new Date()),
                    new ReplaceOptions().upsert(true));
        }
        snapshots.refreshRegions();
    }
}
