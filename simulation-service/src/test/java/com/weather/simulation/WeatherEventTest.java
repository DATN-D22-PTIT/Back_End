package com.weather.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.weather.simulation.support.AbstractIntegrationTest;
import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Mô phỏng trên đợt thời tiết có thật (ai-engine giả): danh sách đợt, chạy với độ mạnh đã chọn, nền là quan trắc, số tỉnh rét
 * hại theo ngày, đánh giá trên bản model tự tái hiện.
 */
class WeatherEventTest extends AbstractIntegrationTest {

    private static final String EVENTS = "/api/v1/simulation/events";
    private static final String SCENARIOS = "/api/v1/simulation/scenarios";
    private static final String SESSIONS = "/api/v1/simulation/sessions";
    private static final String EVENT_ID = "cold-surge-test";
    /** 01 giờ ngày 8/11 giờ Việt Nam. */
    private static final Instant START = Instant.parse("2026-11-07T18:00:00Z");
    private static final int HOURS = 48;

    @BeforeEach
    void seedEvent() {
        ENGINE.events = "[{\"id\":\"" + EVENT_ID + "\",\"type\":\"COLD_SURGE\",\"start\":\"" + START
                + "\",\"hours\":" + HOURS + ",\"source\":\"ERA5\"}]";
    }

    private void deployModel() {
        ENGINE.loadedModelIds.add(insertModel("sim-unet", "1.0", "SIMULATION", "DEPLOYED"));
    }

    private ResultActions run(String eventId, Object strength) throws Exception {
        return mvc.perform(post(EVENTS + "/" + eventId + "/runs").header("Authorization", researcher())
                .contentType(MediaType.APPLICATION_JSON).content(toJson(map("strength", strength))));
    }

    private JsonNode data(String path) throws Exception {
        return body(mvc.perform(get(path).header("Authorization", researcher())).andExpect(status().isOk()).andReturn())
                .path("data");
    }

    private String runAndWait(double strength) throws Exception {
        String id = body(run(EVENT_ID, strength).andExpect(status().isAccepted()).andReturn()).path("data").path("id").asText();
        await(() -> {
            try {
                return List.of("COMPLETED", "FAILED").contains(data(SESSIONS + "/" + id).path("status").asText());
            } catch (Exception e) {
                return false;
            }
        }, Duration.ofSeconds(15));
        assertThat(data(SESSIONS + "/" + id).path("status").asText()).isEqualTo("COMPLETED");
        return id;
    }

    @Test
    void danh_sach_dot_va_khoang_do_manh() throws Exception {
        JsonNode d = data(EVENTS);
        assertThat(d.path("strength").path("min").asDouble()).isZero();
        assertThat(d.path("strength").path("max").asDouble()).isEqualTo(1.5);
        JsonNode e = d.path("items").get(0);
        assertThat(e.path("id").asText()).isEqualTo(EVENT_ID);
        assertThat(e.path("type").asText()).isEqualTo("COLD_SURGE");
        assertThat(Instant.parse(e.path("end").asText())).isEqualTo(START.plus(HOURS, ChronoUnit.HOURS));

        mvc.perform(get(EVENTS).header("Authorization", user())).andExpect(status().isUnauthorized());
        ENGINE.down = true;
        mvc.perform(get(EVENTS).header("Authorization", researcher())).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("simulation.engine.unavailable"));
    }

    @Test
    void kiem_tra_dau_vao_va_khong_de_lai_kich_ban_khi_chua_co_model() throws Exception {
        run("khong-co", 1).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("simulation.event.notFound"));
        run(EVENT_ID, 1.6).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.event.strength.outOfRange"));
        run(EVENT_ID, -0.1).andExpect(status().isBadRequest());
        run(EVENT_ID, null).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("error.validation"));
        run(EVENT_ID, 1.5).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("simulation.model.unavailable"));
        assertThat(mongo.getCollection("simulation_scenarios").countDocuments()).isZero();
        assertThat(mongo.getCollection("simulation_sessions").countDocuments()).isZero();
    }

    @Test
    void chay_dot_nen_la_quan_trac_ret_hai_va_danh_gia() throws Exception {
        deployModel();
        // Hà Nội thực tế 14 °C; Hải Phòng 12 °C; TP. Hồ Chí Minh 28 °C. Dự báo (100 °C) không được dùng làm nền.
        for (int i = 0; i < HOURS; i++) {
            Instant t = START.plus(i, ChronoUnit.HOURS);
            insertObserved("01", t, 14);
            insertObserved("31", t, 12);
            insertObserved("79", t, 28);
            mongo.getCollection("hourly_forecasts").insertOne(new Document("regionCode", "01")
                    .append("forecastTime", Date.from(t)).append("issuedAt", Date.from(START))
                    .append("sourceType", "EXTERNAL_API").append("sourceCode", "OPEN_METEO")
                    .append("metrics", new Document("temp", 100.0)));
        }

        String id = runAndWait(1.25);

        JsonNode s = data(SESSIONS + "/" + id);
        assertThat(s.path("event").path("eventId").asText()).isEqualTo(EVENT_ID);
        assertThat(s.path("event").path("strength").asDouble()).isEqualTo(1.25);
        JsonNode req = ENGINE.lastSimulateRequest;
        assertThat(req.path("event").path("id").asText()).isEqualTo(EVENT_ID);
        assertThat(req.path("event").path("strength").asDouble()).isEqualTo(1.25);
        assertThat(Instant.parse(req.path("start").asText())).isEqualTo(START);
        assertThat(req.path("hours").asInt()).isEqualTo(HOURS);
        assertThat(req.path("regions")).hasSize(3);

        // Kịch bản mạnh hơn 25% (stub: lạnh thêm 2,5 °C); bản tái hiện lệch +1 °C so với thực tế.
        JsonNode hour = data(SESSIONS + "/" + id + "/results/01").path("hours").get(0);
        assertThat(hour.path("baselineSource").asText()).isEqualTo("OBSERVED");
        assertThat(hour.path("baseline").path("temp").asDouble()).isEqualTo(14.0);
        assertThat(hour.path("predicted").path("temp").asDouble()).isEqualTo(11.5);
        assertThat(hour.path("replay").path("temp").asDouble()).isEqualTo(15.0);

        // 48 giờ từ 01h ngày 8/11: chỉ ngày 9/11 đủ 24 giờ (8/11 có 23 giờ, 10/11 có 1 giờ).
        JsonNode cold = data(SESSIONS + "/" + id + "/severe-cold");
        assertThat(cold.path("thresholdCelsius").asDouble()).isEqualTo(13.0);
        assertThat(cold.path("days")).hasSize(1);
        JsonNode day = cold.path("days").get(0);
        assertThat(day.path("date").asText()).isEqualTo("2026-11-09");
        assertThat(day.path("baselineCount").asInt()).isEqualTo(1);
        assertThat(day.path("predictedCount").asInt()).isEqualTo(2);
        assertThat(day.path("regions")).hasSize(2);
        assertThat(day.path("regions").get(0).path("regionName").asText()).isEqualTo("Hà Nội");
        assertThat(day.path("regions").get(0).path("baselineSevere").asBoolean()).isFalse();
        assertThat(day.path("regions").get(0).path("predictedSevere").asBoolean()).isTrue();

        // Đánh giá chấm bản tái hiện (lệch +1), không chấm kịch bản (lệch -2,5).
        JsonNode eval = body(mvc.perform(post(SESSIONS + "/" + id + "/evaluation").header("Authorization", researcher()))
                .andExpect(status().isOk()).andReturn()).path("data");
        for (JsonNode m : eval.path("metrics")) {
            if ("temp".equals(m.path("metricType").asText())) {
                assertThat(m.path("bias").asDouble()).isCloseTo(1.0, within(1e-6));
                assertThat(m.path("baselineN").asInt()).isZero();
            }
        }
    }

    @Test
    void do_manh_nhu_that_ket_qua_la_ban_tai_hien() throws Exception {
        deployModel();
        insertObserved("01", START, 14);
        JsonNode hour = data(SESSIONS + "/" + runAndWait(1) + "/results/01").path("hours").get(0);
        assertThat(hour.path("baseline").path("temp").asDouble()).isEqualTo(14.0);
        assertThat(hour.path("predicted").path("temp").asDouble()).isEqualTo(15.0);
        assertThat(hour.path("replay").path("temp").asDouble()).isEqualTo(15.0);
    }

    @Test
    void dung_lai_kich_ban_cung_do_manh_va_khong_cho_sua() throws Exception {
        deployModel();
        runAndWait(1.5);
        runAndWait(1.5);
        runAndWait(0.0);
        JsonNode list = data(SCENARIOS);
        assertThat(list.path("total").asInt()).isEqualTo(2);
        assertThat(mongo.getCollection("simulation_sessions").countDocuments()).isEqualTo(3);

        JsonNode scenario = list.path("items").get(0);
        Map<String, Object> edit = map("name", "Sửa", "area", map("type", "PROVINCE", "regionCode", "01"),
                "period", map("start", START.toString(), "hours", 6), "adjustedParams", map("temperature", 1.0));
        mvc.perform(put(SCENARIOS + "/" + scenario.path("id").asText()).header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(edit)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("simulation.event.notEditable"));
    }
}
