package com.weather.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.weather.simulation.support.AbstractIntegrationTest;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC3.1 / UC3.6: kịch bản PROVINCE / ZONE / CUSTOM, kiểm tra tham số / thời gian, quyền sở hữu, xóa dây chuyền. */
class ScenarioApiTest extends AbstractIntegrationTest {

    private static final String SCENARIOS = "/api/v1/simulation/scenarios";

    private Map<String, Object> scenario(Map<String, Object> area, Map<String, Object> params) {
        Instant start = Instant.now().truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS);
        return map("name", "Kịch bản nắng nóng", "description", "Thử nghiệm",
                "area", area,
                "period", map("start", start.toString(), "hours", 24),
                "adjustedParams", params);
    }

    private String create(String token, Map<String, Object> body) throws Exception {
        return body(mvc.perform(post(SCENARIOS).header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(body)))
                .andExpect(status().isCreated()).andReturn()).path("data").path("id").asText();
    }

    private static Map<String, Object> square(double minLon, double minLat, double maxLon, double maxLat) {
        return map("type", "Polygon", "coordinates", List.of(List.of(List.of(minLon, minLat), List.of(maxLon, minLat),
                List.of(maxLon, maxLat), List.of(minLon, maxLat), List.of(minLon, minLat))));
    }

    @Test
    void tao_kich_ban_tinh_va_crud() throws Exception {
        String id = create(researcher(), scenario(map("type", "PROVINCE", "regionCode", "01"),
                map("temperature", 2.0, "precipitation", 30.0)));

        mvc.perform(get(SCENARIOS + "/" + id).header("Authorization", researcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Kịch bản nắng nóng"))
                .andExpect(jsonPath("$.data.area.type").value("PROVINCE"))
                .andExpect(jsonPath("$.data.area.regionCode").value("01"))
                .andExpect(jsonPath("$.data.regionCodes[0]").value("01"))
                .andExpect(jsonPath("$.data.period.hours").value(24))
                .andExpect(jsonPath("$.data.adjustedParams.temperature").value(2.0))
                .andExpect(jsonPath("$.data.mode").value("SHOCK"))
                .andExpect(jsonPath("$.data.status").value("READY"))
                .andExpect(jsonPath("$.data.createdBy").value(RESEARCHER_ID));

        Document stored = mongo.getCollection("simulation_scenarios").find().first();
        assertThat(stored.getString("targetRegionCode")).isEqualTo("01");
        assertThat(stored.get("period", Document.class).get("start")).isInstanceOf(Date.class);

        // Sửa: đổi tỉnh + tham số.
        mvc.perform(put(SCENARIOS + "/" + id).header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(scenario(map("type", "PROVINCE", "regionCode", "79"), map("humidity", -10.0)))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.regionCodes[0]").value("79"))
                .andExpect(jsonPath("$.data.adjustedParams.humidity").value(-10.0))
                .andExpect(jsonPath("$.data.adjustedParams.temperature").doesNotExist());

        // Danh sách của mình; người khác không thấy, không đọc được; ADMIN đọc được.
        mvc.perform(get(SCENARIOS).header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.items[0].id").value(id));
        mvc.perform(get(SCENARIOS).header("Authorization", otherResearcher()))
                .andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(SCENARIOS + "/" + id).header("Authorization", otherResearcher()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("error.forbidden"));
        mvc.perform(get(SCENARIOS).param("all", "true").header("Authorization", researcher()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(SCENARIOS).param("all", "true").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get(SCENARIOS + "/" + id).header("Authorization", admin())).andExpect(status().isOk());

        mvc.perform(delete(SCENARIOS + "/" + id).header("Authorization", otherResearcher()))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(SCENARIOS + "/" + id).header("Authorization", researcher())).andExpect(status().isOk());
        mvc.perform(get(SCENARIOS + "/" + id).header("Authorization", researcher()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("simulation.scenario.notFound"));
        mvc.perform(get(SCENARIOS + "/not-an-id").header("Authorization", researcher()))
                .andExpect(status().isNotFound());
    }

    @Test
    void kich_ban_vung_khi_hau_lay_cac_tinh_thanh_vien() throws Exception {
        String id = create(researcher(), scenario(map("type", "ZONE", "zoneCode", "B3"), map()));
        mvc.perform(get(SCENARIOS + "/" + id).header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.area.zoneCode").value("B3"))
                .andExpect(jsonPath("$.data.regionCodes.length()").value(4))
                .andExpect(jsonPath("$.data.regionCodes[0]").value("01"));
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(scenario(map("type", "ZONE", "zoneCode", "X9"), map()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.zone.unknown"));
    }

    @Test
    void vung_tu_ve_tinh_giao_bang_geo_intersects() throws Exception {
        // Hình chữ nhật cắt Hà Nội (01) và Hải Phòng (31), có tham số riêng.
        Map<String, Object> area = map("type", "CUSTOM", "customAreas", List.of(
                map("name", "Đồng bằng", "polygon", square(105.8, 20.6, 106.5, 20.9), "adjustedParams",
                        map("temperature", 3.0))));
        JsonNode data = body(mvc.perform(post(SCENARIOS).header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(scenario(area, map("temperature", 1.0)))))
                .andExpect(status().isCreated()).andReturn()).path("data");
        assertThat(data.path("regionCodes").toString()).isEqualTo("[\"01\",\"31\"]");
        assertThat(data.path("area").path("customAreas").get(0).path("affectedRegionCodes").toString())
                .isEqualTo("[\"01\",\"31\"]");
        assertThat(data.path("area").path("customAreas").get(0).path("adjustedParams").path("temperature").asDouble())
                .isEqualTo(3.0);

        // Vùng trên biển, không giao tỉnh nào.
        Map<String, Object> sea = map("type", "CUSTOM", "customAreas", List.of(map("polygon", square(112, 15, 113, 16))));
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(scenario(sea, map()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.area.empty"));

        // Không phải Polygon.
        Map<String, Object> bad = map("type", "CUSTOM", "customAreas", List.of(map("polygon",
                map("type", "Point", "coordinates", List.of(105.8, 21.0)))));
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(scenario(bad, map()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.area.polygon.invalid"));
    }

    @Test
    void kiem_tra_tham_so_va_thoi_gian() throws Exception {
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(scenario(map("type", "PROVINCE", "regionCode", "01"), map("temperature", 15.0)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.param.outOfRange"));
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(scenario(map("type", "PROVINCE", "regionCode", "01"), map("snow", 1.0)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.param.unknown"));
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(scenario(map("type", "PROVINCE", "regionCode", "99"), map()))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.region.unknown"));
        Map<String, Object> badMode = scenario(map("type", "PROVINCE", "regionCode", "01"), map());
        badMode.put("mode", "FOREVER");
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(badMode)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"));

        Map<String, Object> tooLong = scenario(map("type", "PROVINCE", "regionCode", "01"), map());
        tooLong.put("period", map("start", Instant.now().toString(), "hours", 100));
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(tooLong)).header("Accept-Language", "en"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.period.hours.invalid"))
                .andExpect(jsonPath("$.message").value("Simulation hours must be between 1 and 72"));

        Map<String, Object> tooEarly = scenario(map("type", "PROVINCE", "regionCode", "01"), map());
        tooEarly.put("period", map("start", Instant.now().minus(10, ChronoUnit.DAYS).toString(), "hours", 24));
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(tooEarly)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.period.start.tooEarly"));

        Map<String, Object> noName = scenario(map("type", "PROVINCE", "regionCode", "01"), map());
        noName.put("name", " ");
        mvc.perform(post(SCENARIOS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(noName)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"))
                .andExpect(jsonPath("$.errors.name").value("Vui lòng nhập tên kịch bản"));
    }

    @Test
    void xoa_kich_ban_xoa_ca_phien_ket_qua_danh_gia() throws Exception {
        String id = create(researcher(), scenario(map("type", "PROVINCE", "regionCode", "01"), map()));
        Document session = new Document("scenarioId", id).append("runBy", RESEARCHER_ID).append("status", "COMPLETED")
                .append("createdAt", new Date());
        mongo.getCollection("simulation_sessions").insertOne(session);
        String sessionId = session.getObjectId("_id").toHexString();
        mongo.getCollection("simulation_results").insertOne(new Document("sessionId", sessionId).append("regionCode", "01")
                .append("forecastHour", new Date()).append("predictedMetrics", new Document("temp", 30.0)));
        mongo.getCollection("simulation_evaluations").insertOne(new Document("sessionId", sessionId)
                .append("regionCode", "01").append("evalTime", new Date()).append("metricType", "temp"));

        mvc.perform(delete(SCENARIOS + "/" + id).header("Authorization", admin())).andExpect(status().isOk());
        assertThat(mongo.getCollection("simulation_scenarios").countDocuments()).isZero();
        assertThat(mongo.getCollection("simulation_sessions").countDocuments()).isZero();
        assertThat(mongo.getCollection("simulation_results").countDocuments()).isZero();
        assertThat(mongo.getCollection("simulation_evaluations").countDocuments()).isZero();
    }

    @Test
    void baseline_kiem_tra_tinh() throws Exception {
        mvc.perform(get("/api/v1/simulation/baseline").param("regionCodes", "01,99").header("Authorization", researcher()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.region.unknown"));
        mvc.perform(get("/api/v1/simulation/baseline").header("Authorization", researcher()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.regions.required"));
        mvc.perform(get("/api/v1/simulation/baseline").param("regionCodes", "01").param("hours", "3")
                        .header("Authorization", researcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].regionName").value("Hà Nội"))
                .andExpect(jsonPath("$.data[0].hours.length()").value(3))
                .andExpect(jsonPath("$.data[0].hours[0].source").doesNotExist());
    }
}
