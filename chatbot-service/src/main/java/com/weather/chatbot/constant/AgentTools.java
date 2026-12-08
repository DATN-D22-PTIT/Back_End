package com.weather.chatbot.constant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Danh sách công cụ cho LLM điều phối (định dạng OpenAI tools). Mô tả giữ ngắn vì mỗi lượt gọi đều gửi kèm (tốn token).
 * Thêm một khả năng mới cho chatbot = thêm một công cụ ở đây và một nhánh trong AgentToolExecutor.
 */
public final class AgentTools {

    public static final String GET_WEATHER = "get_weather";
    public static final String COMPARE_YESTERDAY = "compare_yesterday";
    public static final String GET_AIR_QUALITY = "get_air_quality";
    public static final String GET_HAZARDS = "get_hazards";
    public static final String PROPOSE_SIMULATION = "propose_simulation";
    public static final String EXPLAIN_SIMULATION = "explain_simulation";

    /** Khóa thông số mô phỏng (khớp GET /simulation/params) và chú thích đơn vị. */
    public static final Map<String, String> SIMULATION_PARAMS = Map.of(
            "temperature", "độ C, âm là giảm",
            "humidity", "điểm % độ ẩm",
            "precipitation", "% thay đổi lượng mưa (gấp đôi = 100, giảm một nửa = -50)",
            "windSpeed", "% thay đổi tốc độ gió",
            "pressure", "hPa",
            "cloudCover", "điểm % mây");

    public static final List<Map<String, Object>> DEFINITIONS = List.of(
            tool(GET_WEATHER,
                    "Thời tiết một địa điểm: hiện tại, hôm nay, ngày mai, ngày kia hoặc 7 ngày tới.",
                    props(
                            "place", string("Tên tỉnh / thành / phường / xã, viết như người dùng nói"),
                            "when", enumOf("today", "tomorrow", "day_after_tomorrow", "week")),
                    "place", "when"),
            tool(COMPARE_YESTERDAY,
                    "So sánh thời tiết hôm nay với hôm qua (nhiệt độ, độ ẩm, mưa, gió, áp suất).",
                    props("place", string("Tên địa điểm")),
                    "place"),
            tool(GET_AIR_QUALITY,
                    "Chất lượng không khí (AQI, PM2.5, PM10...) của một địa điểm.",
                    props("place", string("Tên địa điểm")),
                    "place"),
            tool(GET_HAZARDS,
                    "Cảnh báo thiên tai, bão hoặc lũ. Bão không cần địa điểm; bỏ trống place thì lấy cả nước.",
                    props(
                            "kind", enumOf("advisories", "storms", "floods"),
                            "place", optionalString("Tên địa điểm (tùy chọn)")),
                    "kind"),
            tool(PROPOSE_SIMULATION,
                    "Đề xuất kịch bản mô phỏng what-if để người dùng bấm xác nhận (không tự chạy). Chỉ điền mức người "
                            + "dùng đã nói rõ.",
                    simulationProps(),
                    "place"),
            tool(EXPLAIN_SIMULATION,
                    "Đọc kết quả phiên mô phỏng đã chạy so với dự báo gốc. Không cần tham số: mặc định phiên hoàn thành gần nhất.",
                    props(
                            "place", optionalString("Tên địa điểm (tùy chọn)"),
                            "session_id", optionalString("Mã phiên mô phỏng (tùy chọn)"))));

    private static Map<String, Object> simulationProps() {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("place", string("Tên địa điểm"));
        SIMULATION_PARAMS.forEach((key, unit) -> p.put(key, Map.of("type", List.of("number", "null"), "description", unit)));
        p.put("hours", Map.of("type", List.of("integer", "null"), "description", "số giờ mô phỏng (1 ngày = 24)"));
        p.put("sustained", Map.of("type", List.of("boolean", "null"), "description",
                "true khi người dùng muốn thay đổi được duy trì suốt thời gian mô phỏng; mặc định áp một lần lúc bắt đầu"));
        return p;
    }

    private static Map<String, Object> tool(String name, String description, Map<String, Object> properties,
                                            String... required) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("type", "object");
        parameters.put("properties", properties);
        if (required.length > 0) {
            parameters.put("required", List.of(required));
        }
        return Map.of("type", "function", "function",
                Map.of("name", name, "description", description, "parameters", parameters));
    }

    private static Map<String, Object> props(Object... keyValues) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            out.put((String) keyValues[i], keyValues[i + 1]);
        }
        return out;
    }

    private static Map<String, Object> string(String description) {
        return Map.of("type", "string", "description", description);
    }

    /** Tham số tùy chọn: model hay điền null khi không có giá trị, nên phải cho phép (nếu không nhà cung cấp từ chối cả lệnh gọi). */
    private static Map<String, Object> optionalString(String description) {
        return Map.of("type", List.of("string", "null"), "description", description);
    }

    private static Map<String, Object> enumOf(String... values) {
        return Map.of("type", "string", "enum", List.of(values));
    }

    private AgentTools() {
    }
}
