package com.weather.service1;

import com.weather.service1.component.UnitCatalog;
import com.weather.service1.support.AbstractIntegrationTest;
import com.weather.service1.model.GridPoint;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.service.GridService;
import com.weather.service1.service.WeatherIngestionService;
import com.weather.service1.service.WeatherSnapshotService;
import com.weather.service1.util.TimeUtils;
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
import static org.hamcrest.Matchers.closeTo;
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

        // Dự báo lưới: mọi điểm lưới + 34 điểm tỉnh, giờ trước + 48 giờ tới; giờ hiện tại của điểm lưới ghi thêm weather_grid_data.
        int expected = (grid.points().size() + 34) * 49;
        assertThat(ingestion.runGridForecastJob()).isEqualTo(expected);
        assertThat(mongo.getCollection("weather_grid_forecast").countDocuments()).isEqualTo(expected);
        assertThat(mongo.getCollection("weather_grid_data").countDocuments()).isEqualTo(grid.points().size());
        assertThat(STUB.lastHourlyForm).containsEntry("forecast_hours", "48").containsEntry("past_hours", "1")
                .containsEntry("wind_speed_unit", "kmh");
        assertThat(STUB.lastHourlyForm.get("hourly").split(",")).hasSize(16);
        Document hnForecast = mongo.getCollection("weather_grid_forecast")
                .find(new Document("pointId", "01").append("kind", "PROVINCE")).first();
        Document fm = hnForecast.get("metrics", Document.class);
        assertThat(fm.getDouble("pressure")).isEqualTo(1008.5);
        assertThat(fm.getDouble("visibility")).isEqualTo(24.0);
        assertThat(fm.getDouble("cape")).isEqualTo(1200.0);
        assertThat(fm.getDouble("uvIndex")).isEqualTo(5.0);
        assertThat(fm.get("dewPoint")).isNotNull();
        // Chạy lại cùng giờ: upsert theo điểm + giờ (không nhân đôi), không ghi trùng weather_grid_data.
        assertThat(ingestion.runGridForecastJob()).isEqualTo(expected);
        assertThat(mongo.getCollection("weather_grid_forecast").countDocuments()).isEqualTo(expected);
        assertThat(mongo.getCollection("weather_grid_data").countDocuments()).isEqualTo(grid.points().size());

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
                .andExpect(jsonPath("$.data.values[0].u").doesNotExist())
                // Chỉ số đi kèm của lớp nhiệt độ (WeatherLayers.EXTRAS): cảm giác như.
                .andExpect(jsonPath("$.data.values[0].extra.feelsLike").value(35.0));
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
                .andExpect(jsonPath("$.data.values[0].probability").value(60.0))
                .andExpect(jsonPath("$.data.values[0].extra").doesNotExist());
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

    @Test
    @Order(6)
    void gridApiReturnsLatestValuesOfEveryGridPoint() throws Exception {
        // Lưới ghi ở Order(1) từ stub Open-Meteo: nhiệt độ 20 + lat % 10, mây 40 %, gió 18 km/h từ hướng 90°, mưa 0,4 mm.
        GridPoint first = grid.points().get(0);
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "temp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.layer").value("temp"))
                .andExpect(jsonPath("$.data.unit").value("°C"))
                .andExpect(jsonPath("$.data.metricField").value("temp"))
                .andExpect(jsonPath("$.data.source").value("Open-Meteo"))
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.observedAt").value(endsWith("+07:00")))
                .andExpect(jsonPath("$.data.points.length()").value(grid.points().size()))
                .andExpect(jsonPath("$.data.points[0].lat").value(first.lat()))
                .andExpect(jsonPath("$.data.points[0].lon").value(first.lon()))
                .andExpect(jsonPath("$.data.points[0].value").value(closeTo(20 + first.lat() % 10, 0.051)))
                .andExpect(jsonPath("$.data.points[0].windDirection").doesNotExist());
        // Có cả điểm biển của Hoàng Sa / Trường Sa (bản đồ nhiệt phủ cả hai quần đảo).
        List<GridPoint> sea = grid.points().stream().filter(GridPoint::sea).toList();
        assertThat(sea).hasSize(2);
        for (GridPoint p : sea) {
            mvc.perform(get("/api/v1/map/weather/grid").param("layer", "temp"))
                    .andExpect(jsonPath("$.data.points[?(@.lat == " + p.lat() + " && @.lon == " + p.lon() + ")]").exists());
        }
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "wind"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit").value("km/h"))
                .andExpect(jsonPath("$.data.metricField").value("windSpeed"))
                .andExpect(jsonPath("$.data.points[0].value").value(18.0))
                .andExpect(jsonPath("$.data.points[0].windDirection").value(90.0))
                .andExpect(jsonPath("$.data.points[0].u").doesNotExist());
        // Khóa lớp bỏ khoảng trắng, không phân biệt hoa thường, như GET /api/v1/map/weather.
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", " RAIN "))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.layer").value("rain"))
                .andExpect(jsonPath("$.data.metricField").value("precipitation"))
                .andExpect(jsonPath("$.data.points[0].value").value(0.4));
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "cloud"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unit").value("%"))
                .andExpect(jsonPath("$.data.points[0].value").value(40.0));
    }

    @Test
    @Order(7)
    void gridApiRejectsUnknownLayerInRequestLanguage() throws Exception {
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "snow"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("weather.layer.invalid"))
                .andExpect(jsonPath("$.message").value("layer không hợp lệ hoặc đang tắt"));
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "snow").header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("weather.layer.invalid"))
                .andExpect(jsonPath("$.message").value("layer is unknown or disabled"));
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "").header("Accept-Language", "en-US,en;q=0.9"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("weather.layer.invalid"))
                .andExpect(jsonPath("$.message").value("layer is unknown or disabled"));
    }

    @Test
    @Order(8)
    void gridStalenessFollowsHourlyGridThreshold() throws Exception {
        try {
            // Không có dự báo lưới giờ hiện tại: lưới hiện tại lùi về bản mới nhất của weather_grid_data.
            mongo.getCollection("weather_grid_forecast").deleteMany(new Document());
            // 60 phút: quá stale-after (45 phút) của dữ liệu tỉnh nhưng còn trong grid-stale-after (90 phút) của lưới theo giờ.
            seedGrid(Instant.now().minus(60, ChronoUnit.MINUTES));
            mvc.perform(get("/api/v1/map/weather/grid").param("layer", "temp"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stale").value(false))
                    .andExpect(jsonPath("$.data.points.length()").value(grid.points().size()))
                    .andExpect(jsonPath("$.data.points[0].value").value(25.0));
            mvc.perform(get("/api/v1/map/weather").param("layer", "temp").param("level", "commune").param("province", "01"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stale").value(false));

            seedGrid(Instant.now().minus(2, ChronoUnit.HOURS));
            mvc.perform(get("/api/v1/map/weather/grid").param("layer", "temp"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stale").value(true))
                    .andExpect(jsonPath("$.data.points.length()").value(grid.points().size()));
            mvc.perform(get("/api/v1/map/weather").param("layer", "temp").param("level", "commune").param("province", "01"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stale").value(true));

            // Không còn bản ghi nào trong grid-lookback: danh sách rỗng, không có observedAt, stale.
            clearGrid();
            mvc.perform(get("/api/v1/map/weather/grid").param("layer", "temp"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.stale").value(true))
                    .andExpect(jsonPath("$.data.observedAt").doesNotExist())
                    .andExpect(jsonPath("$.data.points.length()").value(0));
        } finally {
            // Trả lại lưới mới nhất cho các test dùng chung DB chạy sau.
            clearGrid();
            assertThat(ingestion.runGridForecastJob()).isEqualTo((grid.points().size() + 34) * 49);
            assertThat(mongo.getCollection("weather_grid_data").countDocuments()).isEqualTo(grid.points().size());
        }
    }

    @Test
    @Order(9)
    void newLayersUseProvinceForecastOfCurrentHour() throws Exception {
        String current = TimeUtils.iso(Instant.now().truncatedTo(ChronoUnit.HOURS));
        mvc.perform(get("/api/v1/map/weather").param("layer", "pressure"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.layer").value("pressure"))
                .andExpect(jsonPath("$.data.unit").value("hPa"))
                .andExpect(jsonPath("$.data.metricField").value("pressure"))
                .andExpect(jsonPath("$.data.time").value(current))
                .andExpect(jsonPath("$.data.observedAt").value(current))
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.values.length()").value(34))
                .andExpect(jsonPath("$.data.values[0].value").value(1008.5));
        // Khóa lớp không phân biệt hoa thường, trả khóa gốc.
        UnitCatalog.ProvinceInfo hn = catalog.province("01").orElseThrow();
        double temp = Math.round((20 + hn.lat() % 10) * 10) / 10.0;
        mvc.perform(get("/api/v1/map/weather").param("layer", "DEWPOINT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.layer").value("dewPoint"))
                .andExpect(jsonPath("$.data.values[0].value").value(closeTo(temp - 4, 0.051)));
        mvc.perform(get("/api/v1/map/weather").param("layer", "feelsLike"))
                .andExpect(jsonPath("$.data.values[0].value").value(closeTo(temp + 2, 0.051)));
        mvc.perform(get("/api/v1/map/weather").param("layer", "visibility"))
                .andExpect(jsonPath("$.data.unit").value("km"))
                .andExpect(jsonPath("$.data.values[0].value").value(24.0));
        mvc.perform(get("/api/v1/map/weather").param("layer", "uv"))
                .andExpect(jsonPath("$.data.values[0].value").value(5.0));
        mvc.perform(get("/api/v1/map/weather").param("layer", "thunder"))
                .andExpect(jsonPath("$.data.unit").value("J/kg"))
                .andExpect(jsonPath("$.data.values[0].value").value(1200.0));
        mvc.perform(get("/api/v1/map/weather").param("layer", "gusts"))
                .andExpect(jsonPath("$.data.values[0].value").value(30.0))
                .andExpect(jsonPath("$.data.values[0].windDirection").value(90.0))
                .andExpect(jsonPath("$.data.values[0].u").doesNotExist());
        mvc.perform(get("/api/v1/map/weather").param("layer", "humidity"))
                .andExpect(jsonPath("$.data.unit").value("%"))
                .andExpect(jsonPath("$.data.values[0].value").value(70.0));
        // 4 lớp cũ ở thời điểm hiện tại vẫn dùng số liệu 15 phút (region_weather_current), time = giờ hiện tại.
        mvc.perform(get("/api/v1/map/weather").param("layer", "temp"))
                .andExpect(jsonPath("$.data.time").value(current))
                .andExpect(jsonPath("$.data.values[0].value").value(30.5));
    }

    @Test
    @Order(10)
    void timesAndTimeParameter() throws Exception {
        Instant hour = Instant.now().truncatedTo(ChronoUnit.HOURS);
        mvc.perform(get("/api/v1/map/weather/times"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.current").value(TimeUtils.iso(hour)))
                .andExpect(jsonPath("$.data.issuedAt").value(endsWith("+07:00")))
                .andExpect(jsonPath("$.data.times.length()").value(24))
                .andExpect(jsonPath("$.data.times[0]").value(TimeUtils.iso(hour)))
                .andExpect(jsonPath("$.data.times[23]").value(TimeUtils.iso(hour.plus(23, ChronoUnit.HOURS))));

        String t3 = TimeUtils.iso(hour.plus(3, ChronoUnit.HOURS));
        UnitCatalog.ProvinceInfo hn = catalog.province("01").orElseThrow();
        mvc.perform(get("/api/v1/map/weather").param("layer", "temp").param("time", t3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.time").value(t3))
                .andExpect(jsonPath("$.data.observedAt").value(t3))
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.values.length()").value(34))
                .andExpect(jsonPath("$.data.values[0].value").value(closeTo(20 + hn.lat() % 10 + 0.3, 0.051)));
        // "+" của múi giờ bị giải mã thành khoảng trắng; giờ không tròn được làm tròn xuống.
        mvc.perform(get("/api/v1/map/weather").param("layer", "temp").param("time", t3.replace("+", " ").replace(":00:00", ":20:00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.time").value(t3));
        int communes = catalog.communesOf("01").size();
        mvc.perform(get("/api/v1/map/weather").param("layer", "wind").param("level", "commune").param("province", "01")
                        .param("time", t3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.values.length()").value(communes))
                .andExpect(jsonPath("$.data.values[0].value").value(18.0))
                .andExpect(jsonPath("$.data.values[0].u").value(-5.0));
        GridPoint first = grid.points().get(0);
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "temp").param("time", t3))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.time").value(t3))
                .andExpect(jsonPath("$.data.points.length()").value(grid.points().size()))
                .andExpect(jsonPath("$.data.points[0].value").value(closeTo(20 + first.lat() % 10 + 0.3, 0.051)));
        // Giờ vừa qua (app.weather.time-past-grace) vẫn nhận; giờ địa phương không kèm múi giờ.
        String previous = TimeUtils.iso(hour.minus(1, ChronoUnit.HOURS));
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "cloud").param("time", previous.substring(0, 16)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.time").value(previous))
                .andExpect(jsonPath("$.data.points[0].value").value(40.0));

        mvc.perform(get("/api/v1/map/weather").param("layer", "temp").param("time", "ngày mai"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("weather.time.invalid"));
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "temp")
                        .param("time", TimeUtils.iso(hour.plus(24, ChronoUnit.HOURS))).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("weather.time.outOfRange"))
                .andExpect(jsonPath("$.message").value("time must be within the next 24 forecast hours (from the current hour)"));
        mvc.perform(get("/api/v1/map/weather/grid").param("layer", "temp")
                        .param("time", TimeUtils.iso(hour.minus(2, ChronoUnit.HOURS))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("weather.time.outOfRange"));
    }

    /** Thay toàn bộ weather_grid_data bằng một lượt tại observedAt (cùng chỉ số cho mọi điểm) rồi nạp lại ảnh chụp lưới. */
    private void seedGrid(Instant observedAt) {
        clearGrid();
        WeatherMetrics m = new WeatherMetrics(25.0, 27.0, 80.0, 60.0, 12.0, 180.0, 20.0, 2.5, 70.0, 61, true);
        Document metrics = (Document) mongo.getConverter().convertToMongoType(m);
        List<Document> docs = grid.points().stream()
                .map(p -> new Document("observedAt", Date.from(observedAt))
                        .append("meta", new Document("gridId", p.getId()).append("sourceCode", "OPEN_METEO"))
                        .append("metrics", metrics))
                .toList();
        mongo.getCollection("weather_grid_data").insertMany(docs);
        snapshots.refreshGrid();
    }

    private void clearGrid() {
        mongo.getCollection("weather_grid_data").deleteMany(new Document());
        snapshots.refreshGrid();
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
