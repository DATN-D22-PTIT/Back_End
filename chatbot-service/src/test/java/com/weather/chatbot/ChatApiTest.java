package com.weather.chatbot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.client.OllamaClient;
import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.config.MongoIndexInitializer;
import com.weather.security.jwt.JwtTokenProvider;
import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import org.bson.Document;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiểm thử tích hợp Module 4 (chatbot-service): CRUD hội thoại, hỏi thời tiết, ngữ cảnh câu hỏi tiếp theo, đề xuất &
 * xác nhận mô phỏng, phân quyền 401. Dữ liệu giả lập dùng đúng tên trường của service1 / service2.
 */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false"
})
@AutoConfigureMockMvc
class ChatApiTest {

    private static final String TEST_DB = "wf_test_chat_" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    private static final String BASE = "/api/v1/chat";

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

    @Autowired
    private MongoIndexInitializer indexInitializer;

    @MockBean
    private OllamaClient ollamaClient;

    @MockBean
    private WeatherPlatformClient platformClient;

    // Không gọi LLM ngoài thật trong test; mặc định available() = false nên chatbot dùng câu mẫu.
    @MockBean
    private LlmClient llmClient;

    private String userToken;
    private String researcherToken;

    @AfterAll
    static void cleanupDb() {
        try (MongoClient client = MongoClients.create("mongodb://localhost:27017")) {
            client.getDatabase(TEST_DB).drop();
        }
    }

    @BeforeEach
    void setup() {
        mongoTemplate.dropCollection("chat_conversations");
        mongoTemplate.dropCollection("chat_messages");
        mongoTemplate.dropCollection("administrative_boundaries");
        province("01", "Hà Nội");
        province("31", "Hải Phòng", "Hải Dương", "Hải Phòng");
        province("48", "Đà Nẵng", "Đà Nẵng", "Quảng Nam");
        province("91", "An Giang", "An Giang", "Kiên Giang");

        userToken = "Bearer " + jwtTokenProvider.generateAccessToken(
                "user-1", "user@example.com", "Người dùng", List.of("USER"));
        researcherToken = "Bearer " + jwtTokenProvider.generateAccessToken(
                "researcher-1", "res@example.com", "Nghiên cứu viên", List.of("RESEARCHER"));

        when(ollamaClient.isAvailable()).thenReturn(false);
        when(ollamaClient.generate(anyString(), anyString())).thenReturn(Optional.empty());
        when(ollamaClient.chatJson(anyString(), anyList(), anyString(), anyMap())).thenReturn(Optional.empty());
    }

    @Test
    void hoi_thoi_tiet_ha_noi_tra_du_lieu_that() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 29.5, "humidity", 72, "precipitationMm", 0.4, "windSpeed", 3.4,
                        "isCurrent", true))));

        send(userToken, createConversation(userToken), "Thời tiết Hà Nội hôm nay thế nào?")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("WEATHER_FORECAST_HOURLY"))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("29.5°C")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("0.4 mm")))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty());
    }

    @Test
    void hoi_thoi_tiet_ngay_mai_chi_tra_ve_ngay_mai() throws Exception {
        when(platformClient.getDailyForecast(eq("31"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-11-28", "tempMin", 16.0, "tempMax", 25.0),
                Map.of("date", "2026-11-29", "tempMin", 17.5, "tempMax", 26.5, "precipitationProbability", 0.45),
                Map.of("date", "2026-11-30", "tempMin", 19.0, "tempMax", 27.0))));

        send(userToken, createConversation(userToken), "Thời tiết ngày mai tại Hải Phòng")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("17.5°C")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("45%")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("30/11"))));
    }

    @Test
    void tra_loi_thang_cau_hoi_kem_chi_tiet_va_canh_bao() throws Exception {
        when(platformClient.getDailyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-11-30"),
                Map.of("date", "2026-12-01", "tempMin", 20.5, "tempMax", 25.7, "precipitationProbability", 0.6,
                        "uvIndexMax", 7.2, "windDirectionDominant", 341.8, "windSpeedAvg", 1.3,
                        "condition", Map.of("description", "Nhiều mây"),
                        "sunrise", "2026-12-01T06:17:00+07:00", "sunset", "2026-12-01T17:14:00+07:00"))));
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("time", "2026-12-01T14:00:00+07:00", "precipitationProbability", 0.7),
                Map.of("time", "2026-12-01T15:00:00+07:00", "precipitationMm", 1.2),
                Map.of("time", "2026-12-01T16:00:00+07:00", "precipitationProbability", 0.1))));
        when(platformClient.getAdvisories(anyString())).thenReturn(Map.of("items", List.of(
                Map.of("regionCode", "01", "title", "Mưa lớn", "from", "2026-12-01", "to", "2026-12-02"),
                Map.of("regionCode", "01", "title", "Đã hết hạn", "from", "2026-11-28", "to", "2026-11-29"))));

        when(ollamaClient.chatJson(anyString(), anyList(), anyString(), anyMap()))
                .thenReturn(Optional.of("{\"intent\":\"WEATHER\",\"location\":\"Hà Nội\"}"));

        send(userToken, createConversation(userToken), "mai tôi đi làm ở Hà Nội có cần mặc áo ấm không")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("áo khoác mỏng là đủ")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Nhiều mây")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Giờ dễ mưa: 14–15h")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Gió bắc 1.3 m/s")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("UV cao nhất 7 (cao)")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("mang theo ô cho chắc")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("⚠ Mưa lớn")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("Đã hết hạn"))))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("--"))));
    }

    @Test
    void cau_hoi_tiep_theo_giu_dia_diem_va_chu_de() throws Exception {
        when(platformClient.getDailyForecast(eq("48"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-12-01", "tempMax", 25.0),
                Map.of("date", "2026-12-02", "tempMax", 26.5),
                Map.of("date", "2026-12-03", "tempMax", 27.5))));
        String conv = createConversation(userToken);

        // Chưa nói địa điểm: hỏi lại, không tự lấy Hà Nội.
        send(userToken, conv, "Dự báo thời tiết ngày mai")
                .andExpect(jsonPath("$.data.assistantMessage.content").value("Bạn muốn xem ở tỉnh / thành phố nào?"));
        // Trả lời bằng tên tỉnh: vẫn nhớ đang hỏi dự báo ngày mai.
        send(userToken, conv, "Đà Nẵng")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("26.5°C")));
        send(userToken, conv, "còn ngày kia thì sao?")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("27.5°C")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Đà Nẵng")));
    }

    @Test
    void cau_ngan_chi_noi_them_moc_thoi_gian_van_la_cau_hoi_tiep() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 23.6, "isCurrent", true))));
        when(platformClient.getDailyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-12-01", "tempMax", 25.0),
                Map.of("date", "2026-12-02", "tempMax", 26.0),
                Map.of("date", "2026-12-03", "tempMin", 20.0, "tempMax", 27.5))));
        String conv = createConversation(userToken);

        send(userToken, conv, "thời tiết hôm nay ở hà nội")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("23.6")));
        // Không có từ "còn", không nói lại địa điểm: vẫn phải hiểu là hỏi tiếp về Hà Nội.
        send(userToken, conv, "ngày kia thì sao?")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("WEATHER_FORECAST_HOURLY"))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("27.5")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Hà Nội")));
    }

    @Test
    void bao_lu_va_khong_khi_doc_dung_dinh_dang_api() throws Exception {
        when(platformClient.getStorms(anyString())).thenReturn(Map.of("storms", List.of(
                Map.of("name", "YINXING", "active", true, "maxWindKmh", 150.0, "nearestDistanceKm", 400.0,
                        "affectsVietnam", true),
                Map.of("name", "OLDSTORM", "active", false))));
        when(platformClient.getFloods(anyString())).thenReturn(Map.of("stations", List.of(
                Map.of("name", "Trạm Châu Đốc", "river", "Hậu", "provinceCode", "91", "level", "HIGH",
                        "today", Map.of("discharge", 1234.0), "peak", Map.of("date", "2026-12-02", "level", "HIGH")))));
        when(platformClient.getAirQuality(eq("01"), anyString())).thenReturn(Map.of(
                "current", Map.of("aqi", 87, "levelLabel", "Trung bình", "pm25", 28.1, "pm10", 40.0)));
        String conv = createConversation(userToken);

        send(userToken, conv, "Có cơn bão nào không?")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("STORMS"))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("YINXING")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("OLDSTORM"))));
        send(userToken, conv, "Tình hình lũ ở Kiên Giang")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Trạm Châu Đốc")));
        send(userToken, conv, "AQI Hà Nội")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("87 (Trung bình)")));
    }

    @Test
    void de_xuat_va_xac_nhan_chay_mo_phong_chi_cho_researcher() throws Exception {
        when(platformClient.createScenario(any(), anyString())).thenReturn(Map.of("id", "sc-123"));
        when(platformClient.runScenario(anyString(), any(), anyString())).thenReturn(Map.of("id", "sess-456"));
        when(platformClient.getSession("sess-456", researcherToken)).thenReturn(Map.of(
                "id", "sess-456",
                "scenarioName", "Mô phỏng Hà Nội (24h)",
                "status", "COMPLETED"));
        when(platformClient.getSessionRegionResults("sess-456", "01", researcherToken)).thenReturn(Map.of(
                "regionCode", "01",
                "regionName", "Hà Nội",
                "hours", List.of(Map.of(
                        "baseline", Map.of("temp", 28.0, "humidity", 75.0, "precipitation", 0.0, "windSpeed", 2.5),
                        "predicted", Map.of("temp", 30.0, "humidity", 70.0, "precipitation", 0.2, "windSpeed", 3.1)))));
        String message = "Mô phỏng Hà Nội nhiệt độ tăng 2 độ trong 24 giờ";

        // USER thường bị từ chối tạo thẻ mô phỏng (chỉ được hỏi thời tiết)
        send(userToken, createConversation(userToken), message)
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty());

        // RESEARCHER nhận thẻ xác nhận PENDING, bấm confirm -> CONFIRMED kèm giải thích theo giờ
        String resConv = createConversation(researcherToken);
        MvcResult reply = send(researcherToken, resConv, message)
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.status").value("PENDING"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.regionCode").value("01"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.temperature").value(2.0))
                .andReturn();
        JsonNode root = objectMapper.readTree(reply.getResponse().getContentAsString());
        String messageId = root.path("data").path("assistantMessage").path("id").asText();

        mvc.perform(post(BASE + "/conversations/" + resConv + "/messages/" + messageId + "/confirm")
                        .header("Authorization", researcherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingAction.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.pendingAction.sessionId").value("sess-456"))
                .andExpect(jsonPath("$.data.content").value(containsString("+1h:")));
    }

    @Test
    void mo_phong_thieu_thong_so_thi_hoi_lai_va_kiem_tra_khoang_gia_tri() throws Exception {
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "temperature", "min", -10.0, "max", 10.0, "unit", "°C")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 72));
        String conv = createConversation(researcherToken);

        send(researcherToken, conv, "Mô phỏng Đà Nẵng nóng hơn")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty())
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("bao nhiêu")));
        send(researcherToken, conv, "nhiệt độ tăng 20 độ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty())
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("-10.0")));
        send(researcherToken, conv, "nhiệt độ tăng 2 độ trong 200 giờ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty())
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("72")));
        send(researcherToken, conv, "nhiệt độ tăng 2 độ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.regionCode").value("48"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.temperature").value(2.0));
    }

    @Test
    void dia_danh_cap_xa_tra_qua_service2_va_khong_doan_khi_khong_trung_ten() throws Exception {
        when(ollamaClient.chatJson(anyString(), anyList(), anyString(), anyMap()))
                .thenReturn(Optional.of("{\"intent\":\"WEATHER\",\"location\":\"Sơn Tây\"}"));
        when(platformClient.searchLocations(eq("Sơn Tây"), anyString())).thenReturn(List.of(
                Map.of("locationId", "09574", "name", "Sơn Tây", "fullName", "Phường Sơn Tây, Hà Nội",
                        "level", "COMMUNE", "parentId", "01")));
        when(platformClient.getHourlyForecast(eq("09574"), anyInt(), anyString())).thenReturn(Map.of(
                "items", List.of(Map.of("temperature", 21.0))));

        send(userToken, createConversation(userToken), "Ra đường ở Sơn Tây có cần áo mưa không?")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Phường Sơn Tây")));

        when(platformClient.searchLocations(eq("Sơn Tây"), anyString())).thenReturn(List.of(
                Map.of("locationId", "11111", "name", "Sơn Tây Hạ", "level", "COMMUNE", "parentId", "51")));
        send(userToken, createConversation(userToken), "Thời tiết ở Sơn Tây")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("không tìm thấy")));
    }

    @Test
    void huy_the_mo_phong_va_xoa_hoi_thoai() throws Exception {
        String resConv = createConversation(researcherToken);
        MvcResult reply = send(researcherToken, resConv, "Giả sử Đà Nẵng gió tăng 20% trong 12 giờ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.status").value("PENDING"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.windSpeed").value(20.0))
                .andReturn();
        String messageId = objectMapper.readTree(reply.getResponse().getContentAsString())
                .path("data").path("assistantMessage").path("id").asText();

        mvc.perform(post(BASE + "/conversations/" + resConv + "/messages/" + messageId + "/cancel")
                        .header("Authorization", researcherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pendingAction.status").value("CANCELLED"));

        mvc.perform(get(BASE + "/conversations/" + resConv + "/messages")
                        .header("Authorization", researcherToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2));

        mvc.perform(delete(BASE + "/conversations/" + resConv)
                        .header("Authorization", researcherToken))
                .andExpect(status().isOk());
    }

    @Test
    void lich_su_tro_chuyen_giu_mot_tuan() {
        assertThat(ttlSeconds("chat_conversations", "ttl_chat_conv_updated")).isEqualTo(604800L);
        assertThat(ttlSeconds("chat_messages", "ttl_chat_msg_created")).isEqualTo(604800L);
    }

    @Test
    void llm_viet_cau_tra_loi_khi_so_lieu_dung_va_bi_bo_khi_sai() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 23.6, "humidity", 64, "isCurrent", true))));
        when(llmClient.available()).thenReturn(true);
        when(llmClient.complete(anyString(), anyString()))
                .thenReturn(Optional.of("Hà Nội đang 23,6 độ thôi, khá dễ chịu."))
                .thenReturn(Optional.of("Hà Nội đang 40 độ."));
        String conv = createConversation(userToken);

        send(userToken, conv, "Hà Nội bây giờ bao nhiêu độ?")
                .andExpect(jsonPath("$.data.assistantMessage.content").value("Hà Nội đang 23,6 độ thôi, khá dễ chịu."))
                .andExpect(jsonPath("$.data.assistantMessage.metadata.writtenBy").value("LLM"));
        // Số liệu sai: bỏ câu của LLM, dùng câu mẫu có số thật.
        send(userToken, conv, "Hà Nội bây giờ bao nhiêu độ?")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("23.6°C")))
                .andExpect(jsonPath("$.data.assistantMessage.metadata.writtenBy").value("TEMPLATE"));
    }

    @Test
    void ollama_trich_thong_so_mo_phong_tu_cach_noi_tu_nhien() throws Exception {
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "temperature", "min", -10.0, "max", 10.0, "unit", "°C")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 72));
        when(ollamaClient.chatJson(anyString(), anyList(), anyString(), anyMap())).thenReturn(Optional.of(
                "{\"temperature\":-3,\"humidity\":null,\"precipitation\":null,\"windSpeed\":null,"
                        + "\"pressure\":null,\"cloudCover\":null,\"hours\":48}"));

        send(researcherToken, createConversation(researcherToken), "giả sử Hà Nội trời mát đi 3 độ trong 2 ngày")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.status").value("PENDING"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.temperature").value(-3.0))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.horizonHours").value(48))
                .andExpect(jsonPath("$.data.assistantMessage.metadata.understoodBy").value("LLM"));
    }

    @Test
    void de_xuat_xong_thi_cau_sau_khong_ke_thua_thong_so_cu() throws Exception {
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "temperature", "min", -10.0, "max", 10.0, "unit", "°C")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 72));
        String conv = createConversation(researcherToken);

        send(researcherToken, conv, "Mô phỏng Hà Nội nhiệt độ tăng 3 độ trong 12 giờ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.horizonHours").value(12));
        // Câu mới không nói mức và thời lượng: phải hỏi lại, không lấy 3 độ / 12 giờ của kịch bản trước.
        send(researcherToken, conv, "Mô phỏng Huế nóng hơn")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty())
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("bao nhiêu")));
    }

    @Test
    void ollama_tra_mo_phong_khong_co_can_cu_thi_bi_bo_va_hoi_lai() throws Exception {
        when(ollamaClient.chatJson(anyString(), anyList(), anyString(), anyMap())).thenReturn(Optional.of(
                "{\"temperature\":7,\"humidity\":null,\"precipitation\":null,\"windSpeed\":null,"
                        + "\"pressure\":null,\"cloudCover\":null,\"hours\":null}"));

        // Người dùng không nói mức nào: giá trị 7 do model tự bịa phải bị loại, chatbot hỏi lại.
        send(researcherToken, createConversation(researcherToken), "Mô phỏng Hà Nội nóng hơn")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty())
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("bao nhiêu")));
    }

    @Test
    void dia_danh_cap_xa_go_khong_dau_van_nhan_ra() throws Exception {
        when(platformClient.searchLocations(eq("long bien"), anyString())).thenReturn(List.of(
                Map.of("locationId", "00070", "name", "Long Biên", "fullName", "Phường Long Biên, Hà Nội",
                        "level", "COMMUNE", "parentId", "01")));
        when(platformClient.getHourlyForecast(eq("00070"), anyInt(), anyString())).thenReturn(Map.of(
                "items", List.of(Map.of("temperature", 21.0, "isCurrent", true))));

        send(userToken, createConversation(userToken), "thoi tiet hom nay tai long bien")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Phường Long Biên")));
    }

    @Test
    void phep_tinh_khong_bi_hieu_thanh_mo_phong() throws Exception {
        when(ollamaClient.chatJson(anyString(), anyList(), anyString(), anyMap()))
                .thenReturn(Optional.of("{\"intent\":\"SIMULATE\",\"location\":\"\"}"));

        send(researcherToken, createConversation(researcherToken), "1 cộng 1 bằng mấy")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("GENERAL_HELP"))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("chỉ trả lời được")))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty());
    }

    @Test
    void chao_hoi_duoc_dap_bang_phan_gioi_thieu_khong_bi_tu_choi() throws Exception {
        send(userToken, createConversation(userToken), "Chào bạn")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Mình hỗ trợ")));
    }

    @Test
    void chua_dang_nhap_tra_401() throws Exception {
        mvc.perform(get(BASE + "/conversations"))
                .andExpect(status().isUnauthorized());
    }

    private long ttlSeconds(String collection, String index) {
        // setup() xóa collection trước mỗi test nên tạo lại index như lúc service khởi động.
        indexInitializer.ensureIndexes();
        for (Document d : mongoTemplate.getCollection(collection).listIndexes()) {
            if (index.equals(d.getString("name"))) {
                return ((Number) d.get("expireAfterSeconds")).longValue();
            }
        }
        return -1;
    }

    private ResultActions send(String token, String conversationId, String message) throws Exception {
        return mvc.perform(post(BASE + "/conversations/" + conversationId + "/messages")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("message", message))))
                .andExpect(status().isOk());
    }

    private void province(String code, String name, String... mergedFrom) {
        mongoTemplate.getCollection("administrative_boundaries").insertOne(new Document("_id", code)
                .append("name", name).append("level", "PROVINCE").append("mergedFrom", List.of(mergedFrom)));
    }

    private String createConversation(String token) throws Exception {
        MvcResult res = mvc.perform(post(BASE + "/conversations")
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString())
                .path("data").path("id").asText();
    }
}
