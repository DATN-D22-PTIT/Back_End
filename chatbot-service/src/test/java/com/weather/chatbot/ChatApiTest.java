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
import org.mockito.ArgumentCaptor;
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
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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
    void hoi_khai_niem_chua_co_tieu_chuan_thi_noi_ro_khong_ket_luan() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 25.6, "humidity", 84, "precipitationMm", 0.3, "windSpeed", 0.9, "isCurrent", true))));

        send(userToken, createConversation(userToken), "Hà Nội hôm nay có nồm không")
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(startsWith("Hệ thống chưa có tiêu chí chính thức để kết luận về \"nồm\"")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("84%")));
        // "ơi" có dấu khác "oi": không bị nhận nhầm là khái niệm "oi".
        send(userToken, createConversation(userToken), "Bạn ơi thời tiết Hà Nội hôm nay")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("tiêu chí chính thức"))));
    }

    @Test
    void agent_cuc_bo_chon_cong_cu_con_so_lieu_va_cau_tra_loi_do_luong_luat() throws Exception {
        when(platformClient.getDailyForecast(eq("48"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-11-28", "tempMin", 21.0, "tempMax", 26.0),
                Map.of("date", "2026-11-29", "tempMin", 22.5, "tempMax", 27.5, "precipitationProbability", 0.35))));
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(new LlmClient.Turn("",
                List.of(new LlmClient.ToolCall("1", "get_weather", "{\"place\":\"Đà Nẵng\",\"when\":\"tomorrow\"}")))));

        // Câu không có từ khóa nào: luồng luật cũ không hiểu, agent cục bộ chọn get_weather ngày mai.
        send(userToken, createConversation(userToken), "Đà Nẵng mai sao")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("WEATHER_FORECAST_HOURLY"))
                .andExpect(jsonPath("$.data.assistantMessage.metadata.understoodBy").value("LOCAL_AGENT"))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("22.5°C")));
    }

    @Test
    void agent_cuc_bo_chi_duoc_tra_cau_mau_va_dia_danh_co_trong_hoi_thoai() throws Exception {
        String conversation = createConversation(userToken);
        when(ollamaClient.chatTools(anyString(), anyList(), anyList()))
                .thenReturn(Optional.of(new LlmClient.Turn("Mình là trợ lý thời tiết nên chỉ trả lời được các câu hỏi về thời "
                        + "tiết, chất lượng không khí, cảnh báo, bão, lũ và mô phỏng. Bạn thử hỏi, ví dụ: \"Ngày mai Đà Nẵng có "
                        + "mưa không?\"", List.of())));
        send(userToken, conversation, "1 cộng 1 bằng mấy")
                .andExpect(jsonPath("$.data.assistantMessage.metadata.understoodBy").value("LOCAL_AGENT"))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(startsWith("Mình là trợ lý thời tiết")));

        // Văn bản tự do (có số không có nguồn) bị bỏ, lùi về luồng luật.
        when(ollamaClient.chatTools(anyString(), anyList(), anyList()))
                .thenReturn(Optional.of(new LlmClient.Turn("Hà Nội hôm nay 25 độ.", List.of())));
        send(userToken, conversation, "1 cộng 1 bằng mấy")
                .andExpect(jsonPath("$.data.assistantMessage.metadata.understoodBy").value(not("LOCAL_AGENT")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("25 độ"))));

        // Địa danh không có trong hội thoại (model tự điền) bị bỏ.
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(new LlmClient.Turn("",
                List.of(new LlmClient.ToolCall("1", "get_weather", "{\"place\":\"Huế\",\"when\":\"today\"}")))));
        send(userToken, conversation, "nhiệt độ hôm nay bao nhiêu")
                .andExpect(jsonPath("$.data.assistantMessage.metadata.understoodBy").value(not("LOCAL_AGENT")));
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
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Nhiều mây")))
                // Chỉ liệt kê giờ có lượng mưa dự báo lớn hơn 0 mm (15h), không tự đặt ngưỡng xác suất.
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("trên 0 mm: 15h")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Gió bắc 1.3 m/s")))
                // UV 7: mức High của WHO; không có nhận xét hay lời khuyên chủ quan (áo ấm, mang ô, nóng, lạnh...).
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("UV cao nhất 7 (mức High theo WHO)")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("áo khoác"))))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("mang theo ô"))))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("Gợi ý"))))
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
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("US AQI")));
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
                .thenReturn(Optional.of("Hà Nội đang 23,6 độ thôi."))
                .thenReturn(Optional.of("Hà Nội đang 40 độ."));
        String conv = createConversation(userToken);

        send(userToken, conv, "Hà Nội bây giờ bao nhiêu độ?")
                .andExpect(jsonPath("$.data.assistantMessage.content").value("Hà Nội đang 23,6 độ thôi."))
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
    void hoi_ve_thay_doi_sau_mo_phong_la_hoi_ket_qua_mo_phong() throws Exception {
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "temperature", "min", -10.0, "max", 10.0, "unit", "°C")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 72));
        when(platformClient.listRecentSessions(anyInt(), anyString())).thenReturn(List.of(
                Map.of("id", "sess-1", "status", "COMPLETED", "regionCodes", List.of("01"))));
        when(platformClient.getSessionRegionResults(eq("sess-1"), eq("01"), anyString())).thenReturn(Map.of(
                "regionCode", "01", "regionName", "Hà Nội", "hours", List.of(Map.of(
                        "baseline", Map.of("temp", 20.0, "humidity", 80.0, "precipitation", 0.0, "windSpeed", 1.0),
                        "predicted", Map.of("temp", 25.0, "humidity", 70.0, "precipitation", 0.0, "windSpeed", 1.2)))));
        String conv = createConversation(researcherToken);

        send(researcherToken, conv, "Mô phỏng Hà Nội nhiệt độ tăng 5 độ trong 24 giờ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.status").value("PENDING"));
        // Không nói nơi, không nói ngày, hỏi về mức thay đổi: phải đọc kết quả mô phỏng, không trả dự báo thời tiết.
        send(researcherToken, conv, "gió và độ ẩm thay đổi như nào")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("SIMULATION_EXPLAIN"))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Hà Nội")));
    }

    @Test
    void agent_cuc_bo_chon_canh_bao_chung_nhung_cau_hoi_dich_danh_bao_thi_tra_loi_ve_bao() throws Exception {
        when(platformClient.getStorms(anyString())).thenReturn(Map.of("storms", List.of()));
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(new LlmClient.Turn("",
                List.of(new LlmClient.ToolCall("1", "get_hazards", "{\"kind\":\"advisories\"}")))));

        send(userToken, createConversation(userToken), "hôm nay có bão không")
                .andExpect(jsonPath("$.data.assistantMessage.metadata.understoodBy").value("LOCAL_AGENT"))
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("STORMS"));
    }

    @Test
    void sau_mo_phong_hoi_tinh_khac_bi_anh_huong_the_nao_la_hoi_ket_qua_mo_phong() throws Exception {
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "temperature", "min", -10.0, "max", 10.0, "unit", "°C")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 72));
        when(platformClient.listRecentSessions(anyInt(), anyString())).thenReturn(List.of(
                Map.of("id", "sess-1", "status", "COMPLETED", "regionCodes", List.of("01"))));
        when(platformClient.getSessionRegionResults(eq("sess-1"), eq("31"), anyString())).thenReturn(Map.of(
                "regionCode", "31", "regionName", "Hải Phòng", "hours", List.of(Map.of(
                        "baseline", Map.of("temp", 20.0), "predicted", Map.of("temp", 20.4)))));
        String conv = createConversation(researcherToken);
        send(researcherToken, conv, "Mô phỏng Hà Nội nhiệt độ tăng 2 độ trong 24 giờ")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("nhiệt độ +2 °C")));

        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(new LlmClient.Turn("",
                List.of(new LlmClient.ToolCall("1", "get_weather", "{\"place\":\"Hải Phòng\",\"when\":\"today\"}")))));
        send(researcherToken, conv, "Hải Phòng bị ảnh hưởng thế nào")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("SIMULATION_EXPLAIN"))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Hải Phòng")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("+0.40°C")));

        // Câu hỏi tiếp không nêu mức nào: model lấy lại "+2" từ hội thoại cũng không được tạo kịch bản mới.
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(new LlmClient.Turn("",
                List.of(new LlmClient.ToolCall("1", "propose_simulation", "{\"place\":\"Hải Phòng\",\"humidity\":2}")))));
        send(researcherToken, conv, "còn Hải Phòng thì sao")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("SIMULATION_EXPLAIN"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty());
        // Nêu mức mới thì vẫn là kịch bản mới.
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(new LlmClient.Turn("",
                List.of(new LlmClient.ToolCall("1", "propose_simulation", "{\"place\":\"Hải Phòng\",\"temperature\":3}")))));
        send(researcherToken, conv, "thế Hải Phòng tăng 3 độ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.temperature").value(3.0));
    }

    @Test
    void agent_cuc_bo_hoi_lai_dia_diem_da_noi_ro_thi_luong_luat_tra_loi() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 25.6, "isCurrent", true))));
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(
                new LlmClient.Turn("Bạn muốn xem ở tỉnh / thành phố nào?", List.of())));

        send(userToken, createConversation(userToken), "thoi tiet ha noi hom nay")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("25.6")));
    }

    @Test
    void so_voi_hom_qua_dung_so_lieu_so_sanh_cua_service2() throws Exception {
        when(platformClient.getCompareYesterday(eq("01"), anyString())).thenReturn(Map.of(
                "available", true, "yesterdayDate", "2026-11-29", "todayDate", "2026-11-30",
                "metrics", List.of(Map.of("metric", "TEMP_AVG", "yesterday", 21.0, "today", 23.5, "delta", 2.5, "trend", "UP"))));

        send(userToken, createConversation(userToken), "hôm nay hà nội so với hôm qua nhiệt độ như nào")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("WEATHER_COMPARE_YESTERDAY"))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("21.0")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("23.5")));
    }

    // ---------- chế độ agent (LLM tự chọn công cụ); LLM được giả lập, số liệu lấy từ platformClient giả lập ----------

    private static LlmClient.Turn toolCall(String name, String arguments) {
        return new LlmClient.Turn("", List.of(new LlmClient.ToolCall("call-1", name, arguments)));
    }

    private static LlmClient.Turn say(String text) {
        return new LlmClient.Turn(text, List.of());
    }

    @Test
    void agent_goi_cong_cu_lay_so_lieu_that_roi_viet_cau_tra_loi() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 23.6, "humidity", 64, "isCurrent", true))));
        when(llmClient.available()).thenReturn(true);
        when(llmClient.chat(anyList(), anyList())).thenReturn(
                Optional.of(toolCall("get_weather", "{\"place\":\"Hà Nội\",\"when\":\"today\"}")),
                Optional.of(say("Hà Nội đang 23,6 độ, độ ẩm 64%.")));

        send(userToken, createConversation(userToken), "hà nội bây giờ bao nhiêu độ")
                .andExpect(jsonPath("$.data.assistantMessage.content").value("Hà Nội đang 23,6 độ, độ ẩm 64%."))
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("WEATHER_FORECAST_HOURLY"))
                .andExpect(jsonPath("$.data.assistantMessage.metadata.understoodBy").value("AGENT"))
                .andExpect(jsonPath("$.data.assistantMessage.metadata.tools[0]").value("get_weather"));
    }

    @Test
    void agent_chon_cong_cu_con_model_viet_van_viet_cau_tra_loi_tu_so_lieu() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 23.6, "humidity", 64, "isCurrent", true))));
        when(llmClient.available()).thenReturn(true);
        when(llmClient.chat(anyList(), anyList())).thenReturn(
                Optional.of(toolCall("get_weather", "{\"place\":\"Hà Nội\",\"when\":\"today\"}")));
        // Model viết văn chỉ nhận số liệu của công cụ; model điều phối không phải gọi lần hai.
        when(llmClient.complete(anyString(), contains("23.6"))).thenReturn(Optional.of("Hà Nội đang 23,6 độ nhé."));

        send(userToken, createConversation(userToken), "hà nội bây giờ bao nhiêu độ")
                .andExpect(jsonPath("$.data.assistantMessage.content").value("Hà Nội đang 23,6 độ nhé."))
                .andExpect(jsonPath("$.data.assistantMessage.metadata.understoodBy").value("AGENT"));
        verify(llmClient, times(1)).chat(anyList(), anyList());
    }

    @Test
    void agent_tra_loi_co_so_khong_den_tu_cong_cu_thi_bi_bo_va_lui_ve_luong_cu() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 23.6, "humidity", 64, "isCurrent", true))));
        when(llmClient.available()).thenReturn(true);
        // Model tự bịa 41 độ, không gọi công cụ nào: phải bị loại, chatbot dùng luồng luật + số liệu thật.
        when(llmClient.chat(anyList(), anyList())).thenReturn(Optional.of(say("Hà Nội đang 41 độ.")));

        send(userToken, createConversation(userToken), "Thời tiết Hà Nội hôm nay thế nào?")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("23.6")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("41"))))
                .andExpect(jsonPath("$.data.assistantMessage.metadata.understoodBy").value(not("AGENT")));
    }

    @Test
    void agent_de_xuat_mo_phong_chi_tao_the_cho_nguoi_dung_xac_nhan() throws Exception {
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "precipitation", "min", -100.0, "max", 200.0, "unit", "%")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 72));
        when(llmClient.available()).thenReturn(true);
        when(llmClient.chat(anyList(), anyList())).thenReturn(
                Optional.of(toolCall("propose_simulation", "{\"place\":\"Đà Nẵng\",\"precipitation\":100,\"hours\":48}")),
                Optional.of(say("Mình đã chuẩn bị kịch bản, bạn bấm xác nhận để chạy nhé.")));

        send(researcherToken, createConversation(researcherToken), "mô phỏng đà nẵng mưa gấp đôi trong 2 ngày")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.status").value("PENDING"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.regionCode").value("48"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.horizonHours").value(48))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.precipitation").value(100.0));
    }

    @Test
    void agent_khong_cho_nguoi_dung_thuong_de_xuat_mo_phong() throws Exception {
        when(llmClient.available()).thenReturn(true);
        when(llmClient.chat(anyList(), anyList())).thenReturn(
                Optional.of(toolCall("propose_simulation", "{\"place\":\"Hà Nội\",\"temperature\":2}")),
                Optional.of(say("Tài khoản của bạn chưa được chạy mô phỏng nhé.")));

        send(userToken, createConversation(userToken), "mô phỏng hà nội tăng 2 độ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty());
    }

    @Test
    void agent_nhan_lich_su_hoi_thoai_de_hieu_cau_hoi_tiep() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 23.6, "isCurrent", true))));
        when(platformClient.getDailyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-12-01", "tempMax", 25.0), Map.of("date", "2026-12-02", "tempMax", 27.5),
                Map.of("date", "2026-12-03", "tempMax", 28.0))));
        when(llmClient.available()).thenReturn(true);
        when(llmClient.chat(anyList(), anyList())).thenReturn(
                Optional.of(toolCall("get_weather", "{\"place\":\"Hà Nội\",\"when\":\"today\"}")),
                Optional.of(say("Hà Nội hôm nay khoảng 23,6 độ.")),
                Optional.of(toolCall("get_weather", "{\"place\":\"Hà Nội\",\"when\":\"day_after_tomorrow\"}")),
                Optional.of(say("Ngày kia Hà Nội cao nhất khoảng 28 độ.")));
        String conv = createConversation(userToken);

        send(userToken, conv, "thời tiết hôm nay ở hà nội")
                .andExpect(jsonPath("$.data.assistantMessage.content").value("Hà Nội hôm nay khoảng 23,6 độ."));
        send(userToken, conv, "ngày kia thì sao")
                .andExpect(jsonPath("$.data.assistantMessage.content").value("Ngày kia Hà Nội cao nhất khoảng 28 độ."));

        // Lượt hai (lần gọi thứ ba) phải gửi kèm câu hỏi và câu trả lời của lượt một.
        ArgumentCaptor<List<Map<String, Object>>> captor = ArgumentCaptor.forClass(List.class);
        verify(llmClient, atLeastOnce()).chat(captor.capture(), anyList());
        String sent = captor.getAllValues().get(2).toString();
        assertThat(sent).contains("thời tiết hôm nay ở hà nội").contains("Hà Nội hôm nay khoảng 23,6 độ.");
    }

    @Test
    void agent_loi_hoac_het_han_muc_thi_lui_ve_luong_cu() throws Exception {
        when(platformClient.getHourlyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("temperature", 23.6, "isCurrent", true))));
        when(llmClient.available()).thenReturn(true);
        when(llmClient.chat(anyList(), anyList())).thenReturn(Optional.empty());

        send(userToken, createConversation(userToken), "Thời tiết Hà Nội hôm nay thế nào?")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("23.6")));
    }

    @Test
    void chi_neu_phan_loai_co_nguon_nang_nong_ret_hai_mua_to() throws Exception {
        when(platformClient.getDailyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-12-01"), Map.of("date", "2026-12-02"),
                Map.of("date", "2026-12-03", "tempMin", 27.0, "tempMax", 36.2, "tempMean", 31.0, "precipitationSum", 120.0))));
        when(ollamaClient.chatJson(anyString(), anyList(), anyString(), anyMap()))
                .thenReturn(Optional.of("{\"intent\":\"WEATHER\",\"location\":\"Hà Nội\"}"));

        send(userToken, createConversation(userToken), "ngày kia Hà Nội thế nào")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("nắng nóng theo Quyết định 18/2021/QĐ-TTg")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("mưa rất to")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("rét hại"))));
    }

    @Test
    void chua_dang_nhap_tra_401() throws Exception {
        mvc.perform(get(BASE + "/conversations"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void hoi_lanh_nong_hoac_ao_am_thi_noi_ro_khong_ket_luan_va_doi_chieu_qd18() throws Exception {
        when(platformClient.getDailyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-12-23", "tempMin", 14.0, "tempMax", 19.0, "tempMean", 16.2),
                Map.of("date", "2026-12-24", "tempMin", 15.5, "tempMax", 20.7, "tempMean", 17.8))));

        // "Lạnh" không có tiêu chuẩn: nói rõ không kết luận, rồi đối chiếu tiêu chí rét hại (QĐ 18/2021) mà ngày đó chưa đạt.
        send(userToken, createConversation(userToken), "ngày mai trời ở Hà Nội có lạnh không?")
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(startsWith("Hệ thống chưa có tiêu chí chính thức để kết luận về \"lạnh\"")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("20.7°C")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Chưa đạt tiêu chí rét hại")));
        // Câu hỏi trang phục: không khuyên, chỉ nêu số liệu + đối chiếu tiêu chuẩn.
        send(userToken, createConversation(userToken), "mai ở Hà Nội cần mặc áo ấm không")
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(startsWith("Hệ thống chưa có tiêu chí chính thức để kết luận về \"áo ấm\"")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Chưa đạt tiêu chí rét hại")));
        // "Nắng nóng" có định nghĩa trong QĐ 18/2021: không nói "chưa có tiêu chí", chỉ đối chiếu tiêu chí đó.
        send(userToken, createConversation(userToken), "ngày mai Hà Nội có nắng nóng không")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("tiêu chí chính thức"))))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("Chưa đạt tiêu chí nắng nóng")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("rét hại"))));
    }

    @Test
    void so_sanh_giua_cac_ngay_chi_neu_chenh_lech_so() throws Exception {
        when(platformClient.getDailyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-12-23", "tempMin", 14.9, "tempMax", 19.8, "tempMean", 17.3, "precipitationSum", 0.2),
                Map.of("date", "2026-12-24", "tempMin", 15.5, "tempMax", 20.7, "tempMean", 17.9, "precipitationSum", 0.0),
                Map.of("date", "2026-12-25", "tempMin", 15.4, "tempMax", 19.6, "tempMean", 17.3, "precipitationSum", 2.0))));

        // Câu so sánh trả lời được bằng số: không có câu "chưa có tiêu chí", không nói "lạnh / ấm".
        send(userToken, createConversation(userToken), "mai Hà Nội có lạnh hơn nay không")
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(startsWith("So sánh dự báo tại Hà Nội: ngày mai (24/12) với hôm nay (23/12)")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("17.9°C so với 17.3°C (chênh +0.6°C)")))
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(containsString("→ Ngày mai: nhiệt độ trung bình ngày cao hơn hôm nay 0.6°C.")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("tiêu chí chính thức"))));
        send(userToken, createConversation(userToken), "tuần này Hà Nội ngày nào mưa nhiều nhất")
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(containsString("• Tổng lượng mưa: thấp nhất 24/12 (0 mm), cao nhất 25/12 (2 mm)")));
    }

    @Test
    void so_sanh_hai_noi_chi_neu_chenh_lech_so() throws Exception {
        when(platformClient.getDailyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-12-23", "tempMin", 14.9, "tempMax", 19.8, "tempMean", 17.3, "precipitationSum", 0.2,
                        "windSpeedMax", 3.1, "windSpeedAvg", 2.0),
                Map.of("date", "2026-12-24", "tempMin", 15.5, "tempMax", 20.7, "tempMean", 17.9, "precipitationSum", 0.0,
                        "windSpeedMax", 2.5, "windSpeedAvg", 1.5))));
        when(platformClient.getDailyForecast(eq("48"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-12-23", "tempMin", 20.1, "tempMax", 24.0, "tempMean", 22.0, "precipitationSum", 5.4,
                        "windSpeedMax", 4.0, "windSpeedAvg", 3.0),
                Map.of("date", "2026-12-24", "tempMin", 20.5, "tempMax", 25.3, "tempMean", 22.4, "precipitationSum", 1.2,
                        "windSpeedMax", 3.5, "windSpeedAvg", 2.5))));

        // So hai nơi ngày mai: không hiểu thành so hai ngày của Hà Nội, không nói "lạnh / ấm", không có câu "chưa có tiêu chí".
        send(userToken, createConversation(userToken), "Hà Nội mai có lạnh hơn Đà Nẵng không")
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(startsWith("So sánh dự báo ngày mai (24/12): Hà Nội với Đà Nẵng")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("17.9°C so với 22.4°C (chênh -4.5°C)")))
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(containsString("→ Hà Nội: nhiệt độ trung bình ngày thấp hơn Đà Nẵng 4.5°C.")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("Tổng lượng mưa"))))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("tiêu chí chính thức"))));
        // "So sánh thời tiết" không nói đại lượng: so cả nhiệt độ, mưa, gió (hôm nay).
        send(userToken, createConversation(userToken), "so sánh thời tiết Đà Nẵng và Hà Nội")
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(startsWith("So sánh dự báo hôm nay (23/12): Đà Nẵng với Hà Nội")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("• Tổng lượng mưa: 5.4 mm so với 0.2 mm")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("• Gió mạnh nhất: 4 m/s so với 3.1 m/s")));
        // Tuần: từng ngày.
        send(userToken, createConversation(userToken), "tuần này Hà Nội có mưa nhiều hơn Đà Nẵng không")
                .andExpect(jsonPath("$.data.assistantMessage.content")
                        .value(containsString("• 23/12: tổng lượng mưa 0.2 mm so với 5.4 mm (chênh -5.2 mm)")));
    }

    @Test
    void cac_cau_hay_gap_tra_loi_dung_loai() throws Exception {
        when(platformClient.getDailyForecast(eq("01"), anyInt(), anyString())).thenReturn(Map.of("items", List.of(
                Map.of("date", "2026-12-23", "tempMin", 14.9, "tempMax", 19.8, "precipitationSum", 0.30000000000000004),
                Map.of("date", "2026-12-24", "tempMin", 15.5, "tempMax", 20.7),
                Map.of("date", "2026-12-25", "tempMin", 15.4, "tempMax", 19.6),
                Map.of("date", "2026-12-26", "tempMin", 15.0, "tempMax", 21.0))));
        when(platformClient.getStorms(anyString())).thenReturn(Map.of("storms", List.of()));

        send(userToken, createConversation(userToken), "cảm ơn bạn")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(startsWith("Không có gì")));
        // "3 ngày tới": đúng 3 ngày, số mưa đã làm tròn; agent chọn "ngày kia" thì vẫn theo câu.
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(new LlmClient.Turn("",
                List.of(new LlmClient.ToolCall("1", "get_weather",
                        "{\"place\":\"Hà Nội\",\"when\":\"day_after_tomorrow\"}")))));
        send(userToken, createConversation(userToken), "nhiệt độ hà nội 3 ngày tới")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("- 23/12")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("lượng mưa 0.3 mm")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("- 25/12")))
                .andExpect(jsonPath("$.data.assistantMessage.content").value(not(containsString("- 26/12"))));
        // Agent hỏi lại tỉnh cho câu hỏi cả nước: luồng luật trả lời.
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(
                new LlmClient.Turn("Bạn muốn xem ở tỉnh / thành phố nào?", List.of())));
        send(userToken, createConversation(userToken), "có bão không")
                .andExpect(jsonPath("$.data.assistantMessage.intent").value("STORMS"));
        // Vùng / miền: nói rõ chỉ theo tỉnh.
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(new LlmClient.Turn("",
                List.of(new LlmClient.ToolCall("1", "get_weather", "{\"place\":\"miền bắc\"}")))));
        send(userToken, createConversation(userToken), "thời tiết miền bắc hôm nay")
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("theo từng tỉnh")));
    }

    @Test
    void noi_thoi_luong_sau_the_dang_cho_thi_doi_thoi_luong_cua_the() throws Exception {
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "temperature", "min", -10.0, "max", 10.0, "unit", "°C"),
                Map.of("key", "precipitation", "min", -100.0, "max", 200.0, "unit", "%")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 72));
        String conv = createConversation(researcherToken);

        send(researcherToken, conv, "Mô phỏng Hà Nội nhiệt độ tăng 2 độ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.horizonHours").value(24));
        when(ollamaClient.chatTools(anyString(), anyList(), anyList())).thenReturn(Optional.of(new LlmClient.Turn("",
                List.of(new LlmClient.ToolCall("1", "propose_simulation", "{\"hours\":48}")))));
        send(researcherToken, conv, "48 giờ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.regionCode").value("01"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.horizonHours").value(48))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.temperature").value(2.0));
    }

    @Test
    void mo_phong_gio_theo_km_h_thi_hoi_lai_khong_tu_doi_sang_phan_tram() throws Exception {
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "windSpeed", "min", -100.0, "max", 200.0, "unit", "%")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 72));
        String conv = createConversation(researcherToken);

        send(researcherToken, conv, "Mô phỏng Hà Nội tăng tốc độ gió 2 km/h")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction").isEmpty())
                .andExpect(jsonPath("$.data.assistantMessage.content").value(containsString("phần trăm (%) so với dự báo gốc")));
        // Nói lại theo % thì tạo thẻ; mức 2 (km/h) bị từ chối không được nhớ lại.
        send(researcherToken, conv, "tăng tốc độ gió 30%")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.regionCode").value("01"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.windSpeed").value(30.0));
    }

    @Test
    void them_thong_so_thi_giu_cac_thay_doi_cua_the_dang_cho() throws Exception {
        when(platformClient.getSimulationParams(anyString())).thenReturn(List.of(
                Map.of("key", "temperature", "min", -10.0, "max", 10.0, "unit", "°C"),
                Map.of("key", "windSpeed", "min", -100.0, "max", 200.0, "unit", "%"),
                Map.of("key", "precipitation", "min", -100.0, "max", 200.0, "unit", "%")));
        when(platformClient.getSimulationLimits(anyString())).thenReturn(Map.of("maxHours", 72));
        String conv = createConversation(researcherToken);

        send(researcherToken, conv, "Mô phỏng Hà Nội nhiệt độ tăng 2 độ trong 12 giờ")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.temperature").value(2.0));
        send(researcherToken, conv, "thêm tăng tốc độ gió 30%")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.regionCode").value("01"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.horizonHours").value(12))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.temperature").value(2.0))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.windSpeed").value(30.0));
        // Không nói "thêm": kịch bản mới, không mang theo thay đổi của thẻ trước.
        send(researcherToken, conv, "Mô phỏng Đà Nẵng tăng mưa 20%")
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.regionCode").value("48"))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.precipitation").value(20.0))
                .andExpect(jsonPath("$.data.assistantMessage.pendingAction.modifications.temperature").doesNotExist());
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
