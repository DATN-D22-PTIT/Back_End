package com.weather.chatbot.constant;

import java.util.List;
import java.util.Map;

/** Lời dẫn, ví dụ mẫu và khuôn JSON để LLM phân loại câu hỏi. */
public final class UnderstandingPrompt {

    /** Nhãn LLM được chọn -> ý định của hệ thống. */
    public static final Map<String, String> INTENTS = Map.of(
            "WEATHER", IntentTypes.WEATHER_FORECAST_HOURLY,
            "AIR_QUALITY", IntentTypes.AIR_QUALITY,
            "ADVISORIES", IntentTypes.ADVISORIES,
            "STORMS", IntentTypes.STORMS,
            "FLOODS", IntentTypes.FLOODS,
            "SIMULATE", IntentTypes.SIMULATION_PROPOSE,
            "EXPLAIN", IntentTypes.SIMULATION_EXPLAIN,
            "OTHER", IntentTypes.GENERAL_HELP);

    public static final String SYSTEM = """
            Bạn phân loại câu hỏi gửi tới trợ lý thời tiết Việt Nam. Chỉ trả JSON gồm intent và location.
            intent:
            - WEATHER: thời tiết, mưa, nắng, nhiệt độ, nên mặc gì, có nên mang ô, đi chơi / phơi đồ được không
            - AIR_QUALITY: không khí, bụi, ô nhiễm, có cần đeo khẩu trang vì bụi
            - ADVISORIES: cảnh báo nguy hiểm, nắng nóng, rét hại, mưa lớn đang được cảnh báo
            - STORMS: bão, áp thấp nhiệt đới
            - FLOODS: lũ, ngập, nước sông dâng
            - SIMULATE: yêu cầu giả định / mô phỏng thay đổi thời tiết
            - EXPLAIN: hỏi về kết quả mô phỏng đã chạy
            - OTHER: chào hỏi, cảm ơn, hỏi chuyện không liên quan thời tiết
            location: địa danh được viết trong câu, chép nguyên văn; không có thì để chuỗi rỗng. Không tự đoán.
            """;

    /** Cặp (câu hỏi, JSON mong muốn). */
    public static final List<String[]> EXAMPLES = List.of(
            new String[]{"Ra đường ở Sơn Tây có cần mang áo mưa không?", "{\"intent\":\"WEATHER\",\"location\":\"Sơn Tây\"}"},
            new String[]{"Sáng mai đi chạy bộ ổn không", "{\"intent\":\"WEATHER\",\"location\":\"\"}"},
            new String[]{"Bụi ở Vinh hôm nay thế nào", "{\"intent\":\"AIR_QUALITY\",\"location\":\"Vinh\"}"},
            new String[]{"Biển Đông có xoáy thuận nào không", "{\"intent\":\"STORMS\",\"location\":\"\"}"},
            new String[]{"Nước sông Hồng dâng cao chưa", "{\"intent\":\"FLOODS\",\"location\":\"\"}"},
            new String[]{"Chào bạn, bạn làm được gì", "{\"intent\":\"OTHER\",\"location\":\"\"}"});

    public static Map<String, Object> schema() {
        return Map.of(
                "type", "object",
                "properties", Map.of(
                        "intent", Map.of("type", "string", "enum", INTENTS.keySet().stream().sorted().toList()),
                        "location", Map.of("type", "string")),
                "required", List.of("intent", "location"));
    }

    private UnderstandingPrompt() {
    }
}
