package com.weather.simulation;

import com.fasterxml.jackson.databind.JsonNode;
import com.weather.simulation.service.ExportService;
import com.weather.simulation.support.AbstractIntegrationTest;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC5.3: xuất Excel (SXSSF) chạy nền, tải file, tiêu đề theo ngôn ngữ, quyền, dọn file hết hạn. */
class ExportApiTest extends AbstractIntegrationTest {

    private static final String EXPORTS = "/api/v1/data/exports";

    @Autowired
    private ExportService exportService;

    private JsonNode job(String id, String token) throws Exception {
        return body(mvc.perform(get(EXPORTS + "/" + id).header("Authorization", token)).andReturn()).path("data");
    }

    private void awaitDone(String id, String token) throws InterruptedException {
        await(() -> {
            try {
                String st = job(id, token).path("status").asText();
                return "COMPLETED".equals(st) || "FAILED".equals(st);
            } catch (Exception e) {
                return false;
            }
        }, Duration.ofSeconds(20));
    }

    @Test
    void xuat_quan_trac_ra_xlsx_doc_lai_bang_poi() throws Exception {
        Instant base = Instant.now().truncatedTo(ChronoUnit.HOURS).minus(10, ChronoUnit.HOURS);
        for (int i = 0; i < 5; i++) {
            insertObserved("01", base.plus(i, ChronoUnit.HOURS), 25.0 + i);
            insertObserved("79", base.plus(i, ChronoUnit.HOURS), 30.0 + i);
        }
        JsonNode created = body(mvc.perform(post(EXPORTS).header("Authorization", researcher())
                        .header("Accept-Language", "en").contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("dataset", "OBSERVATIONS", "regionCodes", List.of("01"),
                                "from", base.minus(1, ChronoUnit.HOURS).toString(), "to", Instant.now().toString(),
                                "metrics", List.of("temp", "humidity")))))
                .andExpect(status().isAccepted()).andReturn()).path("data");
        assertThat(created.path("status").asText()).isEqualTo("PENDING");
        assertThat(created.path("dataset").asText()).isEqualTo("OBSERVATIONS");
        assertThat(created.path("filterCriteria").path("dataset").asText()).isEqualTo("OBSERVATIONS");
        assertThat(created.path("filterCriteria").path("metrics").toString()).isEqualTo("[\"temp\",\"humidity\"]");
        assertThat(created.path("requestedBy").asText()).isEqualTo(RESEARCHER_ID);
        assertThat(created.path("requestedByName").asText()).isEqualTo("Test " + RESEARCHER_ID);
        String id = created.path("id").asText();
        awaitDone(id, researcher());

        JsonNode done = job(id, researcher());
        assertThat(done.path("status").asText()).isEqualTo("COMPLETED");
        assertThat(done.path("rowCount").asLong()).isEqualTo(5);
        assertThat(done.path("truncated").asBoolean()).isFalse();
        assertThat(done.path("expiresAt").isNull()).isFalse();
        assertThat(done.path("fileName").asText()).startsWith("weathertwin-observations-").endsWith(".xlsx");

        MvcResult download = mvc.perform(get(EXPORTS + "/" + id + "/download").header("Authorization", researcher()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andReturn();
        String disposition = download.getResponse().getHeader("Content-Disposition");
        assertThat(disposition).startsWith("attachment; filename=\"weathertwin-observations-").endsWith(".xlsx\"");
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(download.getResponse().getContentAsByteArray()))) {
            XSSFSheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getSheetName()).isEqualTo("Observations");
            Row header = sheet.getRow(0);
            assertThat(header.getCell(0).getStringCellValue()).isEqualTo("Time (Asia/Ho_Chi_Minh)");
            assertThat(header.getCell(2).getStringCellValue()).isEqualTo("Region name");
            assertThat(header.getCell(5).getStringCellValue()).isEqualTo("Temperature (°C)");
            assertThat(header.getCell(6).getStringCellValue()).isEqualTo("Humidity (%)");
            assertThat(sheet.getLastRowNum()).isEqualTo(5);
            Row first = sheet.getRow(1);
            assertThat(first.getCell(0).getDateCellValue()).isNotNull();
            assertThat(first.getCell(0).getCellStyle().getDataFormatString()).isEqualTo("yyyy-mm-dd hh:mm");
            assertThat(first.getCell(1).getStringCellValue()).isEqualTo("01");
            assertThat(first.getCell(2).getStringCellValue()).isEqualTo("Hà Nội");
            assertThat(first.getCell(5).getNumericCellValue()).isEqualTo(25.0);
            assertThat(sheet.getPaneInformation().isFreezePane()).isTrue();
            assertThat(sheet.getCTWorksheet().isSetAutoFilter()).isTrue();
        }

        // Người khác không xem / tải được; ADMIN xem được; danh sách của mình.
        mvc.perform(get(EXPORTS + "/" + id).header("Authorization", otherResearcher())).andExpect(status().isUnauthorized());
        mvc.perform(get(EXPORTS + "/" + id + "/download").header("Authorization", otherResearcher()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(EXPORTS + "/" + id).header("Authorization", admin())).andExpect(status().isOk());
        mvc.perform(get(EXPORTS).header("Authorization", researcher()))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(id));
        mvc.perform(get(EXPORTS).header("Authorization", otherResearcher())).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get(EXPORTS).param("all", "true").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.total").value(1));

        // Hết hạn: dọn file, job EXPIRED, tải -> 409.
        Path file = Path.of(mongo.getCollection("export_jobs").find().first().getString("resultFilePath"));
        assertThat(Files.exists(file)).isTrue();
        mongo.getCollection("export_jobs").updateOne(new Document(),
                new Document("$set", new Document("expiresAt", Date.from(Instant.now().minusSeconds(60)))));
        assertThat(exportService.cleanup()).isEqualTo(1);
        assertThat(Files.exists(file)).isFalse();
        assertThat(job(id, researcher()).path("status").asText()).isEqualTo("EXPIRED");
        mvc.perform(get(EXPORTS + "/" + id + "/download").header("Authorization", researcher()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("data.export.not_ready"));
    }

    @Test
    void xuat_du_lieu_thu_thap_tieu_de_tieng_viet() throws Exception {
        Instant now = Instant.now();
        for (int i = 0; i < 3; i++) {
            mongo.getCollection("raw_weather_ingestions").insertOne(new Document("sourceCode", "OPEN_METEO")
                    .append("dataType", "JSON").append("collectedAt", Date.from(now.minus(i + 1, ChronoUnit.HOURS)))
                    .append("status", i == 0 ? "FAILED" : "PROCESSED").append("regionCode", null)
                    .append("errorMessage", i == 0 ? "timeout" : null).append("createdAt", new Date()));
        }
        mongo.getCollection("weather_data_sources").insertOne(new Document("_id", "OPEN_METEO")
                .append("name", "Open-Meteo Forecast API").append("type", "EXTERNAL_API").append("connectionMethod", "REST")
                .append("status", "ACTIVE"));
        String id = body(mvc.perform(post(EXPORTS).header("Authorization", admin()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("dataset", "INGESTIONS")))).andExpect(status().isAccepted()).andReturn())
                .path("data").path("id").asText();
        awaitDone(id, admin());
        assertThat(job(id, admin()).path("rowCount").asLong()).isEqualTo(3);
        MvcResult download = mvc.perform(get(EXPORTS + "/" + id + "/download").header("Authorization", admin()))
                .andExpect(status().isOk()).andReturn();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(download.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getSheetName()).isEqualTo("Dữ liệu thu thập");
            assertThat(sheet.getRow(0).getCell(1).getStringCellValue()).isEqualTo("Mã nguồn");
            assertThat(sheet.getRow(1).getCell(2).getStringCellValue()).isEqualTo("Open-Meteo Forecast API");
            assertThat(sheet.getRow(1).getCell(6).getStringCellValue()).isEqualTo("FAILED");
        }
    }

    @Test
    void kiem_tra_yeu_cau_xuat() throws Exception {
        mvc.perform(post(EXPORTS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("dataset", "SIMULATION_RESULTS"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("data.export.session.required"));
        mvc.perform(post(EXPORTS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("dataset", "FOO"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("error.validation"));
        mvc.perform(post(EXPORTS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("dataset", "OBSERVATIONS", "metrics", List.of("snow")))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("data.export.metric.invalid"));
        mvc.perform(post(EXPORTS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("dataset", "OBSERVATIONS", "from", "2020-01-01T00:00:00Z",
                                "to", "2026-01-01T00:00:00Z"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("data.range.tooLarge"));
        mvc.perform(post(EXPORTS).header("Authorization", user()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("dataset", "OBSERVATIONS"))))
                .andExpect(status().isUnauthorized());

        // Phiên của người khác / chưa xong.
        Document session = new Document("scenarioId", "x").append("runBy", OTHER_RESEARCHER_ID).append("status", "COMPLETED")
                .append("createdAt", new Date());
        mongo.getCollection("simulation_sessions").insertOne(session);
        mvc.perform(post(EXPORTS).header("Authorization", researcher()).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("dataset", "SIMULATION_RESULTS", "sessionId",
                                session.getObjectId("_id").toHexString()))))
                .andExpect(status().isUnauthorized());

        // Job chưa xong -> tải 409.
        Document pending = new Document("requestedBy", RESEARCHER_ID).append("status", "RUNNING").append("format", "XLSX")
                .append("dataset", "OBSERVATIONS").append("createdAt", new Date());
        mongo.getCollection("export_jobs").insertOne(pending);
        mvc.perform(get(EXPORTS + "/" + pending.getObjectId("_id").toHexString() + "/download")
                        .header("Authorization", researcher()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("data.export.not_ready"));
    }

    @Test
    void xuat_ket_qua_mo_phong() throws Exception {
        Document session = new Document("scenarioId", "x").append("runBy", RESEARCHER_ID).append("status", "COMPLETED")
                .append("regionCodes", List.of("01")).append("createdAt", new Date());
        mongo.getCollection("simulation_sessions").insertOne(session);
        String sessionId = session.getObjectId("_id").toHexString();
        Instant t = Instant.now().truncatedTo(ChronoUnit.HOURS);
        for (int i = 0; i < 4; i++) {
            mongo.getCollection("simulation_results").insertOne(new Document("sessionId", sessionId)
                    .append("regionCode", "01").append("forecastHour", Date.from(t.plus(i, ChronoUnit.HOURS)))
                    .append("predictedMetrics", new Document("temp", 31.0 + i))
                    .append("baselineMetrics", new Document("temp", 30.0 + i))
                    .append("baselineSource", "FORECAST"));
        }
        String id = body(mvc.perform(post(EXPORTS).header("Authorization", researcher()).header("Accept-Language", "en")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(map("dataset", "SIMULATION_RESULTS", "sessionId", sessionId,
                                "metrics", List.of("temp")))))
                .andExpect(status().isAccepted()).andReturn()).path("data").path("id").asText();
        awaitDone(id, researcher());
        MvcResult download = mvc.perform(get(EXPORTS + "/" + id + "/download").header("Authorization", researcher()))
                .andExpect(status().isOk()).andReturn();
        assertThat(download.getResponse().getHeader("Content-Disposition"))
                .contains("weathertwin-simulation-results-");
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(download.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheetAt(0);
            assertThat(sheet.getRow(0).getCell(4).getStringCellValue()).isEqualTo("Temperature (°C) - baseline");
            assertThat(sheet.getRow(0).getCell(5).getStringCellValue()).isEqualTo("Temperature (°C) - simulated");
            assertThat(sheet.getLastRowNum()).isEqualTo(4);
            assertThat(sheet.getRow(1).getCell(4).getNumericCellValue()).isEqualTo(30.0);
            assertThat(sheet.getRow(1).getCell(5).getNumericCellValue()).isEqualTo(31.0);
        }
    }
}
