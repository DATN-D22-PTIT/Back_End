package com.weather.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.weather.simulation.support.AbstractIntegrationTest;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Chạy mô phỏng qua ai-engine giả: không có model -> 409, engine không chạy / chưa nạp model -> 503, chạy thành công ->
 * baseline đúng thứ tự ưu tiên, kết quả / timeline / chuỗi theo tỉnh, đánh giá với quan trắc (UC3.3 - UC3.5).
 */
class SimulationRunTest extends AbstractIntegrationTest {

    private static final String SCENARIOS = "/api/v1/simulation/scenarios";
    private static final String SESSIONS = "/api/v1/simulation/sessions";

    /** Kịch bản CUSTOM phủ Hà Nội (01) + Hải Phòng (31), 6 giờ từ {@code start}, duy trì điều chỉnh (SUSTAINED). */
    private String createScenario(Instant start, int hours) throws Exception {
        Map<String, Object> polygon = map("type", "Polygon", "coordinates", List.of(List.of(List.of(105.8, 20.6),
                List.of(106.5, 20.6), List.of(106.5, 20.9), List.of(105.8, 20.9), List.of(105.8, 20.6))));
        Map<String, Object> body = map("name", "Mưa lớn đồng bằng",
                "area", map("type", "CUSTOM", "customAreas", List.of(map("name", "Vùng A", "polygon", polygon,
                        "adjustedParams", map("temperature", 3.0)))),
                "period", map("start", start.toString(), "hours", hours),
                "adjustedParams", map("temperature", 1.0, "precipitation", 50.0), "mode", "SUSTAINED");
        return body(mvc.perform(post(SCENARIOS).header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(body)))
                .andExpect(status().isCreated()).andReturn()).path("data").path("id").asText();
    }

    private JsonNode session(String id) throws Exception {
        return body(mvc.perform(get(SESSIONS + "/" + id).header("Authorization", researcher())).andReturn()).path("data");
    }

    private void awaitTerminal(String sessionId) throws InterruptedException {
        await(() -> {
            try {
                String st = session(sessionId).path("status").asText();
                return "COMPLETED".equals(st) || "FAILED".equals(st);
            } catch (Exception e) {
                return false;
            }
        }, Duration.ofSeconds(15));
    }

    private void seedBaselineSources(Instant start) {
        // hourly_forecasts của 01 cho giờ 2..5: hai lượt phát hành, lượt mới (temp 25) phải thắng.
        var hourly = mongo.getCollection("hourly_forecasts");
        for (int i = 2; i < 6; i++) {
            Date t = Date.from(start.plus(i, ChronoUnit.HOURS));
            hourly.insertOne(new Document("regionCode", "01").append("forecastTime", t)
                    .append("issuedAt", Date.from(start.minus(6, ChronoUnit.HOURS)))
                    .append("sourceType", "EXTERNAL_API").append("sourceCode", "OPEN_METEO")
                    .append("metrics", new Document("temp", 10.0).append("humidity", 50.0)));
            hourly.insertOne(new Document("regionCode", "01").append("forecastTime", t)
                    .append("issuedAt", Date.from(start.minus(1, ChronoUnit.HOURS)))
                    .append("sourceType", "EXTERNAL_API").append("sourceCode", "OPEN_METEO")
                    .append("metrics", new Document("temp", 25.0).append("humidity", 60.0).append("windSpeed", 2.0)));
        }
        // forecast_archive của 01: bắt đầu start − 1h, 10 giờ, temp 100..109 -> giờ 0 = 101, giờ 1 = 102.
        List<Double> temps = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            temps.add(100.0 + i);
        }
        mongo.getCollection("forecast_archive").insertOne(new Document("regionCode", "01")
                .append("issuedAt", Date.from(start.minus(2, ChronoUnit.HOURS)))
                .append("sourceType", "EXTERNAL_API").append("sourceCode", "OPEN_METEO")
                .append("startTime", Date.from(start.minus(1, ChronoUnit.HOURS)))
                .append("stepHours", 1).append("leadHours", 10)
                .append("series", new Document("temp", temps))
                .append("metricsVersion", 2).append("createdAt", new Date()));
        // Quan trắc giờ 0..2 của cả hai tỉnh (01 đã có archive nên không dùng cho baseline của 01).
        for (int i = 0; i < 3; i++) {
            insertObserved("01", start.plus(i, ChronoUnit.HOURS), 30.0);
            insertObserved("31", start.plus(i, ChronoUnit.HOURS), 28.0);
        }
    }

    @Test
    void khong_model_409_engine_khong_san_sang_503() throws Exception {
        Instant start = Instant.now().truncatedTo(ChronoUnit.HOURS);
        String scenarioId = createScenario(start, 6);

        mvc.perform(get("/api/v1/simulation/availability").header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.reason").value("NO_MODEL"))
                .andExpect(jsonPath("$.data.model").doesNotExist())
                .andExpect(jsonPath("$.data.engineReachable").value(true));
        mvc.perform(post(SCENARIOS + "/" + scenarioId + "/runs").header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("simulation.model.unavailable"))
                .andExpect(jsonPath("$.message").value("Chưa có model AI mô phỏng được triển khai"));
        mvc.perform(post(SCENARIOS + "/" + scenarioId + "/runs").header("Authorization", researcher())
                        .header("Accept-Language", "en").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(jsonPath("$.message").value("No simulation AI model is deployed yet"));

        String modelId = insertModel("sim-unet", "1.0", "SIMULATION", "DEPLOYED");
        mvc.perform(get("/api/v1/simulation/availability").header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.reason").value("MODEL_NOT_LOADED"))
                .andExpect(jsonPath("$.data.model.id").value(modelId))
                .andExpect(jsonPath("$.data.model.name").value("sim-unet"));
        mvc.perform(post(SCENARIOS + "/" + scenarioId + "/runs").header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("simulation.engine.unavailable"));

        ENGINE.loadedModelIds.add(modelId);
        ENGINE.down = true;
        mvc.perform(get("/api/v1/simulation/availability").header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.reason").value("ENGINE_DOWN"))
                .andExpect(jsonPath("$.data.engineReachable").value(false));
        mvc.perform(post(SCENARIOS + "/" + scenarioId + "/runs").header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("simulation.engine.unavailable"));

        // Model chỉ định không phải SIMULATION (dữ liệu cũ ghi thẳng vào DB) -> NO_MODEL.
        String otherModel = insertModel("other", "1.0", "OTHER", "DEPLOYED");
        mvc.perform(get("/api/v1/simulation/availability").param("modelVersionId", otherModel)
                        .header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.reason").value("NO_MODEL"));

        assertThat(mongo.getCollection("simulation_sessions").countDocuments()).isZero();
        assertThat(ENGINE.simulateCalls.get()).isZero();
    }

    @Test
    void chay_thanh_cong_ket_qua_timeline_va_danh_gia() throws Exception {
        Instant start = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(3, ChronoUnit.HOURS);
        seedBaselineSources(start);
        String scenarioId = createScenario(start, 6);
        String modelId = insertModel("sim-unet", "2.0", "SIMULATION", "DEPLOYED");
        ENGINE.loadedModelIds.add(modelId);

        mvc.perform(get("/api/v1/simulation/availability").header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.available").value(true))
                .andExpect(jsonPath("$.data.reason").doesNotExist())
                .andExpect(jsonPath("$.data.model.version").value("2.0"));

        // Baseline xem trước: thứ tự ưu tiên forecast -> archive -> quan trắc.
        JsonNode baseline = body(mvc.perform(get("/api/v1/simulation/baseline").param("regionCodes", "01,31")
                .param("start", start.toString()).param("hours", "6").header("Authorization", researcher()))
                .andExpect(status().isOk()).andReturn()).path("data");
        JsonNode hn = baseline.get(0).path("hours");
        assertThat(hn.get(0).path("source").asText()).isEqualTo("FORECAST_ARCHIVE");
        assertThat(hn.get(0).path("temp").asDouble()).isEqualTo(101.0);
        assertThat(hn.get(1).path("temp").asDouble()).isEqualTo(102.0);
        assertThat(hn.get(2).path("source").asText()).isEqualTo("FORECAST");
        assertThat(hn.get(2).path("temp").asDouble()).isEqualTo(25.0);
        JsonNode hp = baseline.get(1).path("hours");
        assertThat(hp.get(0).path("source").asText()).isEqualTo("OBSERVED");
        assertThat(hp.get(0).path("temp").asDouble()).isEqualTo(28.0);
        assertThat(hp.get(4).path("source").isNull()).isTrue();
        assertThat(hp.get(4).path("temp").isNull()).isTrue();

        JsonNode run = body(mvc.perform(post(SCENARIOS + "/" + scenarioId + "/runs").header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(map("note", "lần 1"))))
                .andExpect(status().isAccepted()).andReturn()).path("data");
        assertThat(run.path("status").asText()).isEqualTo("QUEUED");
        assertThat(run.path("modelName").asText()).isEqualTo("sim-unet");
        assertThat(run.path("forecastHours").asInt()).isEqualTo(6);
        String sessionId = run.path("id").asText();
        awaitTerminal(sessionId);

        JsonNode s = session(sessionId);
        assertThat(s.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(s.path("progress").asInt()).isEqualTo(100);
        assertThat(s.path("scenarioName").asText()).isEqualTo("Mưa lớn đồng bằng");
        assertThat(s.path("note").asText()).isEqualTo("lần 1");
        assertThat(s.path("hasEvaluation").asBoolean()).isFalse();
        assertThat(s.path("startedAt").isNull()).isFalse();

        // Request gửi engine theo hợp đồng 2.3.
        JsonNode req = ENGINE.lastSimulateRequest;
        assertThat(req.path("sessionId").asText()).isEqualTo(sessionId);
        assertThat(req.path("modelVersionId").asText()).isEqualTo(modelId);
        assertThat(req.path("hours").asInt()).isEqualTo(6);
        assertThat(req.path("stepHours").asInt()).isEqualTo(1);
        assertThat(req.path("mode").asText()).isEqualTo("SUSTAINED");
        assertThat(s.path("mode").asText()).isEqualTo("SUSTAINED");
        assertThat(Instant.parse(req.path("start").asText())).isEqualTo(start);
        // Mọi tỉnh được gửi (01, 31 thuộc kịch bản; 79 ngoài kịch bản, không điều chỉnh).
        assertThat(req.path("regions")).hasSize(3);
        assertThat(req.path("regions").get(0).path("lat").asDouble()).isEqualTo(20.95);
        assertThat(req.path("regions").get(0).path("baseline")).hasSize(6);
        JsonNode global = req.path("adjustments").path("global");
        assertThat(global.size()).isEqualTo(6);
        assertThat(global.path("temperature").asDouble()).isEqualTo(0.0);
        assertThat(global.path("precipitation").asDouble()).isEqualTo(0.0);
        JsonNode areas = req.path("adjustments").path("areas");
        assertThat(areas).hasSize(2);
        assertThat(areas.get(0).path("regionCodes").toString()).isEqualTo("[\"01\",\"31\"]");
        assertThat(areas.get(0).path("params").path("temperature").asDouble()).isEqualTo(1.0);
        assertThat(areas.get(0).path("params").path("precipitation").asDouble()).isEqualTo(50.0);
        assertThat(areas.get(0).path("params").path("humidity").asDouble()).isEqualTo(0.0);
        assertThat(areas.get(1).path("regionCodes").toString()).isEqualTo("[\"01\",\"31\"]");
        assertThat(areas.get(1).path("params").path("temperature").asDouble()).isEqualTo(3.0);

        // Timeline + kết quả theo giờ + chuỗi theo tỉnh (baseline ổn định đã lưu).
        JsonNode timeline = body(mvc.perform(get(SESSIONS + "/" + sessionId + "/timeline")
                .header("Authorization", researcher())).andReturn()).path("data");
        assertThat(timeline).hasSize(6);
        assertThat(Instant.parse(timeline.get(0).asText())).isEqualTo(start);

        JsonNode atStart = body(mvc.perform(get(SESSIONS + "/" + sessionId + "/results").param("time", start.toString())
                .header("Authorization", researcher())).andReturn()).path("data");
        assertThat(atStart).hasSize(3);
        assertThat(atStart.get(0).path("regionCode").asText()).isEqualTo("01");
        assertThat(atStart.get(0).path("regionName").asText()).isEqualTo("Hà Nội");
        assertThat(atStart.get(0).path("baseline").path("temp").asDouble()).isEqualTo(101.0);
        // Vùng tự vẽ (+3) ghi đè tham số chung (+1) cho 01, 31; 79 ngoài kịch bản giữ nguyên.
        assertThat(atStart.get(0).path("predicted").path("temp").asDouble()).isEqualTo(104.0);
        assertThat(atStart.get(0).path("baselineSource").asText()).isEqualTo("FORECAST_ARCHIVE");
        assertThat(atStart.get(1).path("baseline").path("temp").asDouble()).isEqualTo(28.0);
        assertThat(atStart.get(1).path("predicted").path("temp").asDouble()).isEqualTo(31.0);
        assertThat(atStart.get(2).path("regionCode").asText()).isEqualTo("79");
        assertThat(atStart.get(2).path("predicted").path("temp").asDouble())
                .isEqualTo(atStart.get(2).path("baseline").path("temp").asDouble(20.0));

        JsonNode series = body(mvc.perform(get(SESSIONS + "/" + sessionId + "/results/01")
                .header("Authorization", researcher())).andReturn()).path("data");
        assertThat(series.path("regionName").asText()).isEqualTo("Hà Nội");
        assertThat(series.path("hours")).hasSize(6);
        assertThat(series.path("hours").get(2).path("baseline").path("temp").asDouble()).isEqualTo(25.0);
        assertThat(series.path("hours").get(2).path("predicted").path("temp").asDouble()).isEqualTo(28.0);
        mvc.perform(get(SESSIONS + "/" + sessionId + "/results/79").header("Authorization", researcher()))
                .andExpect(status().isOk());
        mvc.perform(get(SESSIONS + "/" + sessionId + "/results/99").header("Authorization", researcher()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("simulation.result.notFound"));

        // Đánh giá: giờ 0..2 có quan trắc cho cả hai tỉnh.
        mvc.perform(get(SESSIONS + "/" + sessionId + "/evaluation").header("Authorization", researcher()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("simulation.evaluation.notFound"));
        JsonNode eval = body(mvc.perform(post(SESSIONS + "/" + sessionId + "/evaluation").header("Authorization", researcher()))
                .andExpect(status().isOk()).andReturn()).path("data");
        assertThat(eval.path("coverage").path("hoursEvaluated").asInt()).isEqualTo(3);
        assertThat(eval.path("coverage").path("hoursTotal").asInt()).isEqualTo(6);
        assertThat(eval.path("coverage").path("regions").asInt()).isEqualTo(2);
        JsonNode humidity = null;
        for (JsonNode m : eval.path("metrics")) {
            if ("humidity".equals(m.path("metricType").asText())) {
                humidity = m;
            }
        }
        assertThat(humidity).isNotNull();
        assertThat(humidity.path("mae").asDouble()).isEqualTo(5.0);
        assertThat(humidity.path("rmse").asDouble()).isEqualTo(5.0);
        assertThat(humidity.path("bias").asDouble()).isEqualTo(-5.0);
        assertThat(humidity.path("n").asInt()).isEqualTo(6);
        // Sai số dự báo gốc chỉ trên giờ có baseline là dự báo: Hà Nội giờ 0..2 (archive 101, 102; forecast 25; thực đo 30);
        // Hải Phòng dùng quan trắc làm baseline nên bị loại.
        JsonNode temp = null;
        for (JsonNode m : eval.path("metrics")) {
            if ("temp".equals(m.path("metricType").asText())) {
                temp = m;
            }
        }
        assertThat(temp).isNotNull();
        assertThat(temp.path("n").asInt()).isEqualTo(6);
        assertThat(temp.path("baselineN").asInt()).isEqualTo(3);
        assertThat(temp.path("baselineBias").asDouble()).isEqualTo(46.0);
        assertThat(temp.path("baselineMae").asDouble()).isCloseTo(148.0 / 3, within(0.01));
        JsonNode hpTemp = null;
        for (JsonNode m : eval.path("byRegion").get(1).path("metrics")) {
            if ("temp".equals(m.path("metricType").asText())) {
                hpTemp = m;
            }
        }
        assertThat(hpTemp.path("baselineN").asInt()).isZero();
        assertThat(hpTemp.path("baselineRmse").isNull()).isTrue();
        assertThat(eval.path("byRegion")).hasSize(2);
        assertThat(eval.path("byRegion").get(1).path("regionName").asText()).isEqualTo("Hải Phòng");
        assertThat(mongo.getCollection("simulation_evaluations").countDocuments()).isEqualTo(36);

        mvc.perform(get(SESSIONS + "/" + sessionId + "/evaluation").header("Authorization", researcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coverage.hoursEvaluated").value(3));
        // Đánh giá lại thay bản cũ (không nhân đôi).
        mvc.perform(post(SESSIONS + "/" + sessionId + "/evaluation").header("Authorization", researcher()))
                .andExpect(status().isOk());
        assertThat(mongo.getCollection("simulation_evaluations").countDocuments()).isEqualTo(36);

        // Danh sách phiên, ghi chú, quyền, xóa.
        mvc.perform(get(SESSIONS).param("scenarioId", scenarioId).param("status", "COMPLETED")
                        .header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].hasEvaluation").value(true))
                .andExpect(jsonPath("$.data.items[0].scenarioName").value("Mưa lớn đồng bằng"))
                .andExpect(jsonPath("$.data.items[0].modelVersion").value("2.0"));
        mvc.perform(get(SESSIONS).param("status", "WRONG").header("Authorization", researcher()))
                .andExpect(status().isBadRequest());
        mvc.perform(put(SESSIONS + "/" + sessionId + "/note").header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(map("note", "đã kiểm tra"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.note").value("đã kiểm tra"));
        mvc.perform(get(SESSIONS + "/" + sessionId).header("Authorization", otherResearcher()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(SESSIONS + "/" + sessionId).header("Authorization", admin())).andExpect(status().isOk());
        mvc.perform(delete(SESSIONS + "/" + sessionId).header("Authorization", researcher())).andExpect(status().isOk());
        assertThat(mongo.getCollection("simulation_results").countDocuments()).isZero();
        assertThat(mongo.getCollection("simulation_evaluations").countDocuments()).isZero();
        mvc.perform(get(SESSIONS + "/" + sessionId).header("Authorization", researcher()))
                .andExpect(status().isNotFound());
    }

    @Test
    void engine_loi_khi_chay_phien_failed() throws Exception {
        String scenarioId = createScenario(Instant.now().truncatedTo(ChronoUnit.HOURS), 3);
        String modelId = insertModel("sim-unet", "3.0", "SIMULATION", "DEPLOYED");
        ENGINE.loadedModelIds.add(modelId);
        ENGINE.simulateStatus = 500;
        String sessionId = body(mvc.perform(post(SCENARIOS + "/" + scenarioId + "/runs").header("Authorization", researcher()))
                .andExpect(status().isAccepted()).andReturn()).path("data").path("id").asText();
        awaitTerminal(sessionId);
        JsonNode s = session(sessionId);
        assertThat(s.path("status").asText()).isEqualTo("FAILED");
        assertThat(s.path("errorCode").asText()).isEqualTo("simulation.run.engineError");
        assertThat(s.path("errorMessage").asText()).contains("Máy chủ AI trả lỗi", "model.failed");
        assertThat(mongo.getCollection("simulation_results").countDocuments()).isZero();
    }

    @Test
    void danh_gia_khi_chua_co_quan_trac_409() throws Exception {
        String scenarioId = createScenario(Instant.now().truncatedTo(ChronoUnit.HOURS).plus(1, ChronoUnit.HOURS), 3);
        String modelId = insertModel("sim-unet", "4.0", "SIMULATION", "DEPLOYED");
        ENGINE.loadedModelIds.add(modelId);
        String sessionId = body(mvc.perform(post(SCENARIOS + "/" + scenarioId + "/runs").header("Authorization", researcher()))
                .andExpect(status().isAccepted()).andReturn()).path("data").path("id").asText();
        awaitTerminal(sessionId);
        assertThat(session(sessionId).path("status").asText()).isEqualTo("COMPLETED");
        mvc.perform(post(SESSIONS + "/" + sessionId + "/evaluation").header("Authorization", researcher()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("simulation.evaluation.no_observations"));

        Document running = new Document("scenarioId", scenarioId).append("runBy", RESEARCHER_ID).append("status", "RUNNING")
                .append("createdAt", new Date());
        mongo.getCollection("simulation_sessions").insertOne(running);
        mvc.perform(post(SESSIONS + "/" + running.getObjectId("_id").toHexString() + "/evaluation")
                        .header("Authorization", researcher()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("simulation.session.notCompleted"));
    }
}
