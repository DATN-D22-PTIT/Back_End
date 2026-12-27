package com.weather.chatbot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.security.jwt.JwtTokenProvider;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Chạy thử (không phải kiểm thử tự động): gửi một loạt câu hỏi qua luồng thật (agent cục bộ trên Ollama + luồng luật), dữ
 * liệu thời tiết giả lập, in câu trả lời ra target/chat-probe.txt để đọc. Chỉ chạy khi -Dchatbot.probe=true.
 */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
class ChatProbeTest {

    private static final String TEST_DB = "wf_test_probe_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);

    @DynamicPropertySource
    static void mongoProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.data.mongodb.uri", () -> "mongodb://localhost:27017/" + TEST_DB);
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private JwtTokenProvider jwtTokenProvider;
    @Autowired
    private MongoTemplate mongoTemplate;
    @MockBean
    private WeatherPlatformClient platformClient;
    @MockBean
    private LlmClient llmClient;

    @AfterAll
    static void cleanupDb() {
        try (MongoClient client = MongoClients.create("mongodb://localhost:27017")) {
            client.getDatabase(TEST_DB).drop();
        }
    }

    @Test
    void probe() throws Exception {
        Assumptions.assumeTrue(Boolean.getBoolean("chatbot.probe"), "chỉ chạy khi -Dchatbot.probe=true");
        loadProvinces();
        mockData();
        String user = "Bearer " + jwtTokenProvider.generateAccessToken("u-1", "u@example.com", "U", List.of("USER"));
        String res = "Bearer " + jwtTokenProvider.generateAccessToken("r-1", "r@example.com", "R", List.of("RESEARCHER"));

        List<String> out = new ArrayList<>();
        List<String> lines = Files.readAllLines(Path.of(System.getProperty("chatbot.probe.file")), StandardCharsets.UTF_8);
        String conv = null;
        String token = user;
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("---")) {
                // Hội thoại mới; "--- R" = tài khoản RESEARCHER.
                token = line.contains("R") ? res : user;
                conv = createConversation(token);
                out.add("========================================");
                continue;
            }
            if (conv == null) {
                conv = createConversation(token);
            }
            JsonNode msg = send(token, conv, line);
            out.add("Q: " + line);
            out.add("[" + msg.path("intent").asText() + " | " + msg.path("metadata").path("understoodBy").asText() + "]");
            out.add(msg.path("content").asText());
            if (!msg.path("pendingAction").isMissingNode() && !msg.path("pendingAction").isNull()) {
                out.add("CARD: " + msg.path("pendingAction").toString());
            }
            out.add("");
        }
        Files.write(Path.of("target", "chat-probe.txt"), out, StandardCharsets.UTF_8);
    }

    private void loadProvinces() throws Exception {
        mongoTemplate.dropCollection("administrative_boundaries");
        try (InputStream in = getClass().getResourceAsStream("/provinces.tsv")) {
            for (String row : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                String[] f = row.trim().split("\\|", -1);
                if (f.length < 2) {
                    continue;
                }
                List<String> merged = f.length > 2 && !f[2].isBlank() ? List.of(f[2].split("/")) : List.of();
                mongoTemplate.getCollection("administrative_boundaries").insertOne(new Document("_id", f[0])
                        .append("name", f[1]).append("level", "PROVINCE").append("mergedFrom", merged));
            }
        }
    }

    private void mockData() {
        when(platformClient.getHourlyForecast(anyString(), anyInt(), anyString())).thenAnswer(inv -> {
            int k = Math.abs(inv.getArgument(0, String.class).hashCode()) % 7;
            List<Map<String, Object>> items = new ArrayList<>();
            LocalDateTime t = LocalDateTime.now().withMinute(0).withSecond(0).withNano(0);
            for (int i = 0; i < 48; i++) {
                Map<String, Object> h = new LinkedHashMap<>();
                h.put("time", t.plusHours(i) + ":00+07:00");
                h.put("temperature", 16.0 + k + (i % 24 > 6 && i % 24 < 15 ? 4 : 0));
                h.put("apparentTemperature", 15.0 + k);
                h.put("humidity", 70 + k);
                h.put("precipitationMm", i % 5 == 0 ? 0.6 : 0.0);
                h.put("precipitationProbability", i % 5 == 0 ? 0.6 : 0.1);
                h.put("windSpeed", 2.0 + k / 2.0);
                h.put("windDirection", 45);
                h.put("cloudCover", 60);
                h.put("isCurrent", i == 0);
                items.add(h);
            }
            return Map.of("items", items);
        });
        when(platformClient.getDailyForecast(anyString(), anyInt(), anyString())).thenAnswer(inv -> {
            int k = Math.abs(inv.getArgument(0, String.class).hashCode()) % 7;
            List<Map<String, Object>> items = new ArrayList<>();
            for (int i = 0; i < 7; i++) {
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("date", LocalDate.now().plusDays(i).toString());
                d.put("tempMin", 12.0 + k + i % 3);
                d.put("tempMax", 20.0 + k + i % 4);
                d.put("tempMean", 15.5 + k + i % 3);
                d.put("precipitationSum", (i * 1.7) % 5);
                d.put("precipitationProbability", 0.1 * (i + 1));
                d.put("windSpeedMax", 4.0 + i % 3);
                d.put("windSpeedAvg", 2.0 + i % 2);
                items.add(d);
            }
            return Map.of("items", items);
        });
        when(platformClient.getCompareYesterday(anyString(), anyString())).thenReturn(Map.of(
                "available", true, "yesterdayDate", LocalDate.now().minusDays(1).toString(),
                "todayDate", LocalDate.now().toString(),
                "metrics", List.of(Map.of("metric", "TEMP_AVG", "yesterday", 17.0, "today", 15.5, "delta", -1.5,
                        "trend", "DOWN"))));
        when(platformClient.getAirQuality(anyString(), anyString())).thenReturn(Map.of(
                "current", Map.of("aqi", 132, "levelLabel", "Không tốt cho nhóm nhạy cảm", "pm25", 48.1, "pm10", 70.0)));
        when(platformClient.getAdvisories(anyString())).thenReturn(Map.of("items", List.of()));
        when(platformClient.getStorms(anyString())).thenReturn(Map.of("storms", List.of()));
        when(platformClient.getFloods(anyString())).thenReturn(Map.of("stations", List.of()));
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "temperature", "min", -10.0, "max", 10.0, "unit", "°C"),
                Map.of("key", "humidity", "min", -30.0, "max", 30.0, "unit", "%"),
                Map.of("key", "precipitation", "min", -100.0, "max", 200.0, "unit", "%"),
                Map.of("key", "windSpeed", "min", -100.0, "max", 200.0, "unit", "%"),
                Map.of("key", "pressure", "min", -20.0, "max", 20.0, "unit", "hPa"),
                Map.of("key", "cloudCover", "min", -50.0, "max", 50.0, "unit", "%")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 168));
        when(platformClient.listRecentSessions(anyInt(), anyString())).thenReturn(List.of());
    }

    private String createConversation(String token) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/chat/conversations").header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString()).path("data").path("id").asText();
    }

    private JsonNode send(String token, String conv, String message) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/chat/conversations/" + conv + "/messages")
                .header("Authorization", token).header("Accept-Language", "vi")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("message", message)))).andReturn();
        return objectMapper.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .path("data").path("assistantMessage");
    }
}
