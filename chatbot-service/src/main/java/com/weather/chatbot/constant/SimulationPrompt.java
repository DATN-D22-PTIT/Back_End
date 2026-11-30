package com.weather.chatbot.constant;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Lời dẫn, ví dụ mẫu và khuôn JSON để Ollama trích thông số mô phỏng từ câu nói. */
public final class SimulationPrompt {

    /** Khóa thông số khớp GET /api/v1/simulation/params. */
    public static final List<String> PARAMS =
            List.of("temperature", "humidity", "precipitation", "windSpeed", "pressure", "cloudCover");

    /** Cách nói nhân / chia (không dấu) -> mức thay đổi phần trăm tương ứng (chỉ dùng để xác minh căn cứ). */
    public static final Map<String, Double> MULTIPLIERS = Map.of(
            "gap doi", 100.0, "gap ba", 200.0, "gap bon", 300.0, "mot nua", 50.0, "gap ruoi", 50.0, "nua", 50.0);

    /** Số viết bằng chữ (không dấu). */
    public static final Map<String, Double> NUMBER_WORDS = numberWords();

    public static final String SYSTEM = """
            Bạn trích thông số kịch bản mô phỏng thời tiết từ câu của người dùng. Chỉ trả JSON.
            Mỗi trường là mức thay đổi người dùng yêu cầu, số âm là giảm, null nếu không nhắc tới:
            - temperature: độ C (tăng 2 độ -> 2; lạnh đi 4 độ -> -4)
            - humidity: điểm phần trăm độ ẩm (giảm 10% -> -10)
            - precipitation: phần trăm thay đổi lượng mưa (gấp đôi -> 100; gấp ba -> 200; giảm một nửa -> -50)
            - windSpeed: phần trăm thay đổi tốc độ gió (tăng 20% -> 20)
            - pressure: hPa (tụt 8 hPa -> -8)
            - cloudCover: điểm phần trăm mây (giảm 20% -> -20)
            - hours: số giờ mô phỏng (1 ngày = 24 giờ), null nếu không nói.
            Chỉ điền khi người dùng nói rõ mức. "Mưa nhiều hơn" mà không nói mức thì để null. Không tự bịa số.
            """;

    /** Cặp (câu nói, JSON mong muốn). */
    public static final List<String[]> EXAMPLES = List.of(
            new String[]{"Mô phỏng Hà Nội mưa gấp đôi trong 2 ngày",
                    "{\"temperature\":null,\"humidity\":null,\"precipitation\":100,\"windSpeed\":null,\"pressure\":null,"
                            + "\"cloudCover\":null,\"hours\":48}"},
            new String[]{"giả sử Huế trời lạnh đi 3 độ",
                    "{\"temperature\":-3,\"humidity\":null,\"precipitation\":null,\"windSpeed\":null,\"pressure\":null,"
                            + "\"cloudCover\":null,\"hours\":null}"},
            new String[]{"thử xem Đà Nẵng mưa nhiều hơn thì sao",
                    "{\"temperature\":null,\"humidity\":null,\"precipitation\":null,\"windSpeed\":null,\"pressure\":null,"
                            + "\"cloudCover\":null,\"hours\":null}"});

    public static Map<String, Object> schema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        for (String key : PARAMS) {
            properties.put(key, Map.of("type", List.of("number", "null")));
        }
        properties.put("hours", Map.of("type", List.of("integer", "null")));
        List<String> required = new java.util.ArrayList<>(PARAMS);
        required.add("hours");
        return Map.of("type", "object", "properties", properties, "required", required);
    }

    private static Map<String, Double> numberWords() {
        String[] words = {"mot", "hai", "ba", "bon", "nam", "sau", "bay", "tam", "chin", "muoi"};
        Map<String, Double> out = new LinkedHashMap<>();
        for (int i = 0; i < words.length; i++) {
            out.put(words[i], i + 1.0);
        }
        return out;
    }

    private SimulationPrompt() {
    }
}
