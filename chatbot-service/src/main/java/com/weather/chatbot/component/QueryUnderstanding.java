package com.weather.chatbot.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.OllamaClient;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.constant.SimulationPrompt;
import com.weather.chatbot.constant.UnderstandingPrompt;
import com.weather.chatbot.util.TextUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hiểu một câu nói trong ngữ cảnh hội thoại. Từ khóa rõ ràng được ưu tiên; câu không có từ khóa thì hỏi LLM (JSON theo
 * khuôn cố định); câu chỉ bổ sung địa điểm / thời gian thì kế thừa chủ đề trước. LLM không cung cấp con số nào.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QueryUnderstanding {

    private static final Pattern FOLLOW_UP = Pattern.compile("^(con|the con|vay con|the|vay|what about|and)\\b");
    private static final Pattern PLACE_AFTER_PREPOSITION = Pattern.compile(
            "(?:^|\\s)(?:ở|tại|Ở|Tại)\\s+(\\p{Lu}\\p{L}*(?:\\s+\\p{Lu}\\p{L}*){0,3})");

    // Địa danh viết thường / không dấu sau "ở" / "tại": "thoi tiet hom nay tai long bien" -> "long bien".
    private static final Pattern PLACE_PLAIN = Pattern.compile("(?:^| )(?:o|tai) ([a-z0-9 ]+?)"
            + "(?= (?:hom nay|ngay mai|ngay kia|bay gio|hien tai|the nao|ra sao|co |khong|duoc|nhu the nao|bao nhieu|"
            + "thoi tiet|mai|nay|nong|lanh|mua)\\b|$)");

    private final IntentFallbackParser parser;
    private final ProvinceGazetteer gazetteer;
    private final OllamaClient ollamaClient;
    private final ObjectMapper objectMapper;

    /** Chủ đề và thông số còn nhớ từ lượt trước (mọi trường có thể null). */
    public record Context(String intent, IntentFallbackParser.TimeScope timeScope, Map<String, Double> adjustments,
                          Integer hours, Boolean sustained) {

        public static Context empty() {
            return new Context(null, null, null, null, null);
        }
    }

    /**
     * Kết quả phân tích. place: tỉnh nhận ra được; placeText: địa danh khác (xã, thành phố...) cần tra tiếp;
     * timeScope / hours null nếu không nói. sustained: kịch bản mô phỏng muốn duy trì thay đổi suốt thời gian mô phỏng.
     */
    public record ParsedQuery(String intent, IntentFallbackParser.TimeScope timeScope, ProvinceGazetteer.Place place,
                              String placeText, String sessionId, Integer hours, Map<String, Double> adjustments,
                              String understoodBy, boolean sustained) {
    }

    public ParsedQuery understand(String message, Context context) {
        Optional<String> keyword = parser.detectIntent(message);
        Optional<ProvinceGazetteer.Place> place = gazetteer.find(message);
        Optional<IntentFallbackParser.TimeScope> time = parser.detectTimeScope(message);
        Map<String, Double> adjustments = parser.extractAdjustments(message);
        Integer hours = parser.extractHours(message).orElse(null);
        boolean sustained = parser.asksSustained(message);

        String words = TextUtils.words(message);
        boolean followUp = context.intent() != null && !IntentTypes.GENERAL_HELP.equals(context.intent())
                && (FOLLOW_UP.matcher(words).find() || (place.isPresent() && words.split(" ").length <= 4)
                // "ngày kia thì sao?", "7 ngày tới nhé": câu ngắn không có chủ đề nhưng nói thêm mốc thời gian.
                || (keyword.isEmpty() && time.isPresent() && words.split(" ").length <= 6));

        // Chỉ gọi LLM khi còn thiếu chủ đề, hoặc câu có thể nhắc địa danh không phải tên tỉnh.
        Optional<LlmReading> llm = Optional.empty();
        if (place.isEmpty() || (keyword.isEmpty() && !followUp)) {
            llm = askModel(message);
        }

        String intent;
        String understoodBy;
        if (keyword.isPresent()) {
            intent = keyword.get();
            understoodBy = "KEYWORD";
        } else if (followUp) {
            intent = context.intent();
            understoodBy = "CONTEXT";
        } else if (llm.isPresent()) {
            intent = llm.get().intent();
            understoodBy = "LLM";
            if (IntentTypes.SIMULATION_PROPOSE.equals(intent) && !parser.mentionsParameter(message)) {
                intent = IntentTypes.GENERAL_HELP;
            }
        } else {
            intent = IntentTypes.GENERAL_HELP;
            understoodBy = "KEYWORD";
        }

        // Vừa đề xuất / giải thích mô phỏng mà hỏi "gió và độ ẩm thay đổi thế nào" (không nói nơi, không nói ngày):
        // người dùng hỏi kết quả mô phỏng, không phải dự báo thời tiết.
        boolean afterSimulation = IntentTypes.SIMULATION_PROPOSE.equals(context.intent())
                || IntentTypes.SIMULATION_EXPLAIN.equals(context.intent());
        if (afterSimulation && IntentTypes.WEATHER_FORECAST_HOURLY.equals(intent) && place.isEmpty() && time.isEmpty()
                && parser.asksAboutChange(message)) {
            intent = IntentTypes.SIMULATION_EXPLAIN;
            understoodBy = "CONTEXT";
        }

        String placeText = null;
        if (place.isEmpty()) {
            placeText = llm.map(LlmReading::location).filter(l -> appearsIn(l, message)).orElseGet(() -> {
                Matcher m = PLACE_AFTER_PREPOSITION.matcher(message);
                if (m.find()) {
                    return m.group(1);
                }
                Matcher plain = PLACE_PLAIN.matcher(TextUtils.words(message));
                return plain.find() && plain.group(1).split(" ").length <= 4 ? plain.group(1) : null;
            });
        }

        // Luật không tách được mức thay đổi (vd. "gấp đôi", "lạnh đi 4 độ") thì nhờ Ollama; mọi giá trị đều phải có căn cứ trong câu.
        if (IntentTypes.SIMULATION_PROPOSE.equals(intent) && adjustments.isEmpty()) {
            Optional<SimulationReading> sim = askSimulation(message);
            if (sim.isPresent()) {
                adjustments = sim.get().adjustments();
                hours = hours != null ? hours : sim.get().hours();
                understoodBy = "LLM";
            }
        }

        IntentFallbackParser.TimeScope timeScope = time.orElse(followUp ? context.timeScope() : null);
        if (IntentTypes.SIMULATION_PROPOSE.equals(intent) && IntentTypes.SIMULATION_PROPOSE.equals(context.intent())) {
            if (adjustments.isEmpty() && context.adjustments() != null) {
                adjustments = new LinkedHashMap<>(context.adjustments());
            }
            hours = hours != null ? hours : context.hours();
            sustained = sustained || Boolean.TRUE.equals(context.sustained());
        }
        return new ParsedQuery(intent, timeScope, place.orElse(null), placeText, parser.extractSessionId(message), hours,
                adjustments, understoodBy, sustained);
    }

    /** Địa danh LLM trả về phải thật sự có trong câu (chặn LLM tự điền địa điểm). */
    private boolean appearsIn(String location, String message) {
        String needle = TextUtils.words(location);
        return !needle.isEmpty() && (" " + TextUtils.words(message) + " ").contains(" " + needle + " ");
    }

    private Optional<LlmReading> askModel(String message) {
        return ollamaClient.chatJson(UnderstandingPrompt.SYSTEM, UnderstandingPrompt.EXAMPLES, message,
                UnderstandingPrompt.schema()).flatMap(this::read);
    }

    /** Nhờ Ollama trích thông số mô phỏng theo JSON schema, rồi giữ lại những giá trị có căn cứ trong câu nói. */
    private Optional<SimulationReading> askSimulation(String message) {
        return ollamaClient.chatJson(SimulationPrompt.SYSTEM, SimulationPrompt.EXAMPLES, message, SimulationPrompt.schema())
                .flatMap(json -> readSimulation(json, message));
    }

    private Optional<SimulationReading> readSimulation(String json, String message) {
        try {
            JsonNode node = objectMapper.readTree(json);
            String normalized = TextUtils.words(message);
            Map<String, Double> adjustments = new LinkedHashMap<>();
            for (String key : SimulationPrompt.PARAMS) {
                JsonNode v = node.path(key);
                if (v.isNumber() && v.asDouble() != 0 && parser.mentionsParameter(key, message)
                        && justified(Math.abs(v.asDouble()), normalized)) {
                    adjustments.put(key, v.asDouble());
                }
            }
            JsonNode h = node.path("hours");
            Integer hours = h.isInt() && h.asInt() > 0 && (justified(h.asInt(), normalized)
                    || (h.asInt() % 24 == 0 && justified(h.asInt() / 24, normalized))) ? h.asInt() : null;
            return adjustments.isEmpty() ? Optional.empty() : Optional.of(new SimulationReading(adjustments, hours));
        } catch (Exception ex) {
            log.debug("Ollama trả JSON mô phỏng không đọc được: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    /** Giá trị có căn cứ nếu câu có đúng số đó (chữ số hoặc chữ), hoặc cách nói gấp đôi / một nửa... tương ứng. */
    private boolean justified(double value, String words) {
        String padded = " " + words + " ";
        for (String token : words.split(" ")) {
            Double n = SimulationPrompt.NUMBER_WORDS.get(token);
            if (n != null && Math.abs(n - value) < 1e-9) {
                return true;
            }
            if (token.matches("\\d+") && Math.abs(Double.parseDouble(token) - value) < 1e-9) {
                return true;
            }
        }
        // "2,5" / "2.5" được tách thành "2 5" bởi words(): ghép lại các cặp số liền nhau.
        Matcher decimal = Pattern.compile("(\\d+) (\\d)(?= |$)").matcher(words);
        while (decimal.find()) {
            if (Math.abs(Double.parseDouble(decimal.group(1) + "." + decimal.group(2)) - value) < 1e-9) {
                return true;
            }
        }
        for (Map.Entry<String, Double> m : SimulationPrompt.MULTIPLIERS.entrySet()) {
            if (padded.contains(" " + m.getKey() + " ") && Math.abs(m.getValue() - value) < 1e-9) {
                return true;
            }
        }
        return false;
    }

    private Optional<LlmReading> read(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            String intent = UnderstandingPrompt.INTENTS.get(node.path("intent").asText());
            return intent == null ? Optional.empty()
                    : Optional.of(new LlmReading(intent, node.path("location").asText("").trim()));
        } catch (Exception ex) {
            log.debug("LLM trả JSON không đọc được: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private record LlmReading(String intent, String location) {
    }

    private record SimulationReading(Map<String, Double> adjustments, Integer hours) {
    }
}
