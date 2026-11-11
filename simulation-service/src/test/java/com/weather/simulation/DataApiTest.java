package com.weather.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.weather.simulation.support.AbstractIntegrationTest;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Module 5: dữ liệu thu thập (UC5.1), tra cứu quan trắc (UC5.2), model AI (UC5.4), nguồn dữ liệu (UC5.5). */
class DataApiTest extends AbstractIntegrationTest {

    private void source(String code, String name, String type) {
        mongo.getCollection("weather_data_sources").insertOne(new Document("_id", code).append("name", name)
                .append("type", type).append("connectionMethod", "REST").append("status", "ACTIVE")
                .append("lastSyncAt", null).append("createdAt", new Date()));
    }

    private void ingestion(String source, Instant at, String status, String region) {
        mongo.getCollection("raw_weather_ingestions").insertOne(new Document("sourceCode", source).append("dataType", "JSON")
                .append("collectedAt", Date.from(at)).append("status", status).append("regionCode", region)
                .append("dataPath", null).append("errorMessage", "FAILED".equals(status) ? "timeout" : null)
                .append("processedAt", Date.from(at)).append("createdAt", new Date()));
    }

    @Test
    void du_lieu_thu_thap_danh_sach_loc_va_thong_ke() throws Exception {
        source("OPEN_METEO", "Open-Meteo Forecast API", "EXTERNAL_API");
        source("GDACS", "GDACS Tropical Cyclones", "EXTERNAL_API");
        Instant now = Instant.now();
        ingestion("OPEN_METEO", now.minus(1, ChronoUnit.HOURS), "PROCESSED", null);
        ingestion("OPEN_METEO", now.minus(2, ChronoUnit.HOURS), "FAILED", null);
        ingestion("OPEN_METEO", now.minus(3, ChronoUnit.HOURS), "PROCESSED", "01");
        ingestion("GDACS", now.minus(30, ChronoUnit.MINUTES), "PROCESSED", null);
        ingestion("GDACS", now.minus(10, ChronoUnit.DAYS), "PROCESSED", null);

        mvc.perform(get("/api/v1/data/ingestions").param("size", "2").header("Authorization", researcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(5))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2))
                .andExpect(jsonPath("$.data.items[0].sourceCode").value("GDACS"))
                .andExpect(jsonPath("$.data.items[0].sourceName").value("GDACS Tropical Cyclones"));
        mvc.perform(get("/api/v1/data/ingestions").param("sourceCode", "OPEN_METEO").param("status", "FAILED")
                        .header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].errorMessage").value("timeout"));
        mvc.perform(get("/api/v1/data/ingestions").param("regionCode", "01").header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].regionName").value("Hà Nội"));
        mvc.perform(get("/api/v1/data/ingestions").param("from", now.minus(1, ChronoUnit.DAYS).toString())
                        .header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.total").value(4));
        mvc.perform(get("/api/v1/data/ingestions").param("from", "abc").header("Authorization", researcher()))
                .andExpect(status().isBadRequest());

        mvc.perform(get("/api/v1/data/ingestions/summary").param("from", now.minus(1, ChronoUnit.DAYS).toString())
                        .header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.total").value(4))
                .andExpect(jsonPath("$.data.byStatus.PROCESSED").value(3))
                .andExpect(jsonPath("$.data.byStatus.FAILED").value(1))
                .andExpect(jsonPath("$.data.bySource.length()").value(2))
                .andExpect(jsonPath("$.data.bySource[1].sourceCode").value("OPEN_METEO"))
                .andExpect(jsonPath("$.data.bySource[1].sourceName").value("Open-Meteo Forecast API"))
                .andExpect(jsonPath("$.data.bySource[1].total").value(3))
                .andExpect(jsonPath("$.data.bySource[1].failed").value(1));
    }

    @Test
    void tra_cuu_quan_trac() throws Exception {
        Instant base = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(5, ChronoUnit.HOURS);
        for (int i = 0; i < 4; i++) {
            insertObserved("01", base.plus(i, ChronoUnit.HOURS), 20.0 + i);
            insertObserved("79", base.plus(i, ChronoUnit.HOURS), 30.0 + i);
        }
        mvc.perform(get("/api/v1/data/observations").param("regionCode", "01").header("Authorization", researcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(4))
                .andExpect(jsonPath("$.data.items[0].temp").value(20.0))
                .andExpect(jsonPath("$.data.items[0].regionName").value("Hà Nội"))
                .andExpect(jsonPath("$.data.items[0].granularity").value("HOURLY"))
                .andExpect(jsonPath("$.data.items[0].sourceCode").value("OPEN_METEO_ARCHIVE"))
                .andExpect(jsonPath("$.data.items[0].windSpeed").value(2.5));
        mvc.perform(get("/api/v1/data/observations").param("sort", "desc").param("size", "3")
                        .header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.total").value(8))
                .andExpect(jsonPath("$.data.items.length()").value(3))
                .andExpect(jsonPath("$.data.items[0].temp").value(23.0));
        mvc.perform(get("/api/v1/data/observations").param("from", "2026-01-01T00:00:00Z")
                        .param("to", "2026-03-01T00:00:00Z").header("Authorization", researcher()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("data.range.tooLarge"));
        mvc.perform(get("/api/v1/data/observations").param("granularity", "WEEKLY").header("Authorization", researcher()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("data.granularity.invalid"));
    }

    @Test
    void nguon_du_lieu_crud_trang_thai_dong_bo() throws Exception {
        source("OPEN_METEO", "Open-Meteo Forecast API", "EXTERNAL_API");
        source("OPEN_METEO_ARCHIVE", "Open-Meteo Historical (ERA5)", "EXTERNAL_API");
        source("RAINVIEWER", "RainViewer Radar", "RADAR");
        ingestion("OPEN_METEO", Instant.now().minus(1, ChronoUnit.HOURS), "FAILED", null);
        ingestion("OPEN_METEO", Instant.now().minus(2, ChronoUnit.HOURS), "PROCESSED", null);

        JsonNode list = body(mvc.perform(get("/api/v1/data/sources").header("Authorization", researcher()))
                .andExpect(status().isOk()).andReturn()).path("data");
        assertThat(list).hasSize(3);
        assertThat(list.get(0).path("code").asText()).isEqualTo("OPEN_METEO");
        assertThat(list.get(0).path("syncSupported").asBoolean()).isTrue();
        assertThat(list.get(0).path("lastIngestion").path("status").asText()).isEqualTo("FAILED");
        assertThat(list.get(1).path("syncSupported").asBoolean()).isTrue();
        assertThat(list.get(1).path("lastIngestion").isNull()).isTrue();
        assertThat(list.get(2).path("code").asText()).isEqualTo("RAINVIEWER");
        assertThat(list.get(2).path("syncSupported").asBoolean()).isFalse();

        // Thêm / trùng / mã sai.
        String create = toJson(map("code", "HOBO_STATION", "name", "Trạm HOBO", "type", "SENSOR",
                "connectionMethod", "FILE_UPLOAD", "coverageArea", "Hà Nội", "config", map("interval", 10)));
        mvc.perform(post("/api/v1/data/sources").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(create))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("HOBO_STATION"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.syncSupported").value(false))
                .andExpect(jsonPath("$.data.config.interval").value(10));
        mvc.perform(post("/api/v1/data/sources").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(create))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("data.source.duplicate"));
        mvc.perform(post("/api/v1/data/sources").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("code", "bad code", "name", "x", "type", "SENSOR", "connectionMethod", "REST"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.code").exists());

        // Sửa (không đụng status / lastSyncAt), đổi trạng thái.
        mvc.perform(put("/api/v1/data/sources/HOBO_STATION").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("name", "Trạm HOBO 2", "type", "SENSOR", "connectionMethod", "MANUAL",
                                "endpointUrl", "ftp://example.org"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Trạm HOBO 2"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.config").doesNotExist());
        mvc.perform(put("/api/v1/data/sources/OPEN_METEO/status").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(map("status", "INACTIVE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INACTIVE"));
        mvc.perform(put("/api/v1/data/sources/OPEN_METEO/status").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(map("status", "ERROR"))))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/data/sources/NOPE/status").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(map("status", "ACTIVE"))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("data.source.notFound"));

        // Đồng bộ: chuyển tiếp Authorization tới service sở hữu.
        String adminToken = admin();
        mvc.perform(post("/api/v1/data/sources/OPEN_METEO/sync").header("Authorization", adminToken))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.data.sourceCode").value("OPEN_METEO"))
                .andExpect(jsonPath("$.data.started").value(true))
                .andExpect(jsonPath("$.data.service").value("service1"));
        assertThat(SERVICE1.lastAuthorization).isEqualTo(adminToken);
        assertThat(SERVICE1.lastSource).isEqualTo("OPEN_METEO");
        mvc.perform(post("/api/v1/data/sources/OPEN_METEO_ARCHIVE/sync").header("Authorization", adminToken))
                .andExpect(status().isAccepted());
        assertThat(SERVICE2.lastSource).isEqualTo("OPEN_METEO_ARCHIVE");
        mvc.perform(post("/api/v1/data/sources/RAINVIEWER/sync").header("Authorization", adminToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("data.source.sync_unsupported"));
        SERVICE1.fail = true;
        mvc.perform(post("/api/v1/data/sources/OPEN_METEO/sync").header("Authorization", adminToken))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("data.source.sync_failed"));
        mvc.perform(post("/api/v1/data/sources/OPEN_METEO/sync").header("Authorization", researcher()))
                .andExpect(status().isUnauthorized());

        // Xóa: nguồn có job / có dữ liệu -> 409; nguồn mới không dùng -> xóa được.
        mvc.perform(delete("/api/v1/data/sources/OPEN_METEO").header("Authorization", admin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("data.source.in_use"));
        mvc.perform(delete("/api/v1/data/sources/HOBO_STATION").header("Authorization", admin()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/data/sources/HOBO_STATION").header("Authorization", admin()))
                .andExpect(status().isNotFound());
    }

    @Test
    void model_ai_dang_ky_trien_khai_va_xoa() throws Exception {
        String request = toJson(map("name", "unet-vn", "version", "1.0", "purpose", "SIMULATION",
                "framework", "PyTorch", "artifactPath", "/srv/models/unet-vn/1.0",
                "metrics", map("rmseTemp", 1.2), "changelog", "Bản đầu", "trainingInfo", map("epochs", 20)));
        JsonNode first = body(mvc.perform(post("/api/v1/data/models").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isCreated()).andReturn()).path("data");
        assertThat(first.path("status").asText()).isEqualTo("DRAFT");
        assertThat(first.path("createdBy").asText()).isEqualTo(ADMIN_ID);
        assertThat(first.path("metrics").path("rmseTemp").asDouble()).isEqualTo(1.2);
        assertThat(first.path("loaded").asBoolean()).isFalse();
        String firstId = first.path("id").asText();
        mvc.perform(post("/api/v1/data/models").header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(request))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("data.model.duplicate"));
        mvc.perform(post("/api/v1/data/models").header("Authorization", researcher())
                        .contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isUnauthorized());

        // Triển khai bản 1, rồi bản 2 -> bản 1 RETIRED; engine được yêu cầu nạp lại.
        mvc.perform(put("/api/v1/data/models/" + firstId + "/status").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(map("status", "DEPLOYED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DEPLOYED"))
                .andExpect(jsonPath("$.data.deployedAt").exists());
        assertThat(ENGINE.reloadCalls.get()).isEqualTo(1);

        String secondId = body(mvc.perform(post("/api/v1/data/models").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("name", "unet-vn", "version", "2.0", "purpose", "SIMULATION",
                                "artifactPath", "/srv/models/unet-vn/2.0"))))
                .andExpect(status().isCreated()).andReturn()).path("data").path("id").asText();
        // Bản ghi mục đích khác (dữ liệu cũ, ghi thẳng vào DB) không bị ảnh hưởng khi triển khai model SIMULATION.
        String otherId = insertModel("other-model", "1.0", "OTHER", "DEPLOYED");
        ENGINE.loadedModelIds.add(secondId);
        mvc.perform(put("/api/v1/data/models/" + secondId + "/status").header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON).content(toJson(map("status", "DEPLOYED"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.loaded").value(true));
        mvc.perform(get("/api/v1/data/models/" + firstId).header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.status").value("RETIRED"));
        mvc.perform(get("/api/v1/data/models/" + otherId).header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.status").value("DEPLOYED"));
        mvc.perform(get("/api/v1/data/models").param("purpose", "SIMULATION").param("status", "DEPLOYED")
                        .header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(secondId))
                .andExpect(jsonPath("$.data[0].loaded").value(true));

        // Bản DEPLOYED không đổi artifact; đổi changelog được.
        mvc.perform(put("/api/v1/data/models/" + secondId).header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("name", "unet-vn", "version", "2.0", "purpose", "SIMULATION",
                                "artifactPath", "/srv/other"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("data.model.artifact_locked"));
        mvc.perform(put("/api/v1/data/models/" + secondId).header("Authorization", admin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("name", "unet-vn", "version", "2.0", "purpose", "SIMULATION",
                                "artifactPath", "/srv/models/unet-vn/2.0", "changelog", "Sửa mô tả"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.changelog").value("Sửa mô tả"));

        // Xóa: DEPLOYED -> 409; RETIRED đã dùng trong phiên -> 409; RETIRED chưa dùng -> xóa được.
        mvc.perform(delete("/api/v1/data/models/" + secondId).header("Authorization", admin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("data.model.delete_status"));
        mongo.getCollection("simulation_sessions").insertOne(new Document("scenarioId", "x").append("runBy", ADMIN_ID)
                .append("status", "COMPLETED").append("modelVersionId", firstId).append("createdAt", new Date()));
        mvc.perform(delete("/api/v1/data/models/" + firstId).header("Authorization", admin()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("data.model.in_use"));
        mongo.getCollection("simulation_sessions").deleteMany(new Document());
        mvc.perform(delete("/api/v1/data/models/" + firstId).header("Authorization", admin())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/data/models/" + firstId).header("Authorization", admin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("data.model.notFound"));
        mvc.perform(get("/api/v1/data/models/" + new ObjectId().toHexString()).header("Authorization", admin()))
                .andExpect(status().isNotFound());
    }

    @Test
    void trang_thai_engine() throws Exception {
        ENGINE.loadedModelIds.add("abc123");
        mvc.perform(get("/api/v1/data/models/engine").header("Authorization", researcher()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reachable").value(true))
                .andExpect(jsonPath("$.data.version").value("0.1.0-test"))
                .andExpect(jsonPath("$.data.loadedModels[0].id").value("abc123"))
                .andExpect(jsonPath("$.data.checkedAt").exists());
        ENGINE.down = true;
        mvc.perform(get("/api/v1/data/models/engine").header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.reachable").value(false))
                .andExpect(jsonPath("$.data.loadedModels.length()").value(0));
    }
}
