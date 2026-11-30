package com.weather.chatbot.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.OllamaClient;
import com.weather.chatbot.constant.IntentTypes;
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

    private final IntentFallbackParser parser;
    private final ProvinceGazetteer gazetteer;
    private final OllamaClient ollamaClient;
    private final ObjectMapper objectMapper;

    /** Chủ đề và thông số còn nhớ từ lượt trước (mọi trường có thể null). */
    public record Context(String intent, IntentFallbackParser.TimeScope timeScope, Map<String, Double> adjustments,
                          Integer hours) {

        public static Context empty() {
            return new Context(null, null, null, null);
        }
    }

    /**
     * Kết quả phân tích. place: tỉnh nhận ra được; placeText: địa danh khác (xã, thành phố...) cần tra tiếp;
     * timeScope / hours null nếu không nói.
     */
    public record ParsedQuery(String intent, IntentFallbackParser.TimeScope timeScope, ProvinceGazetteer.Place place,
                              String placeText, String sessionId, Integer hours, Map<String, Double> adjustments,
                              String understoodBy) {
    }

    public ParsedQuery understand(String message, Context context) {
        Optional<String> keyword = parser.detectIntent(message);
        Optional<ProvinceGazetteer.Place> place = gazetteer.find(message);
        Optional<IntentFallbackParser.TimeScope> time = parser.detectTimeScope(message);
        Map<String, Double> adjustments = parser.extractAdjustments(message);
        Integer hours = parser.extractHours(message).orElse(null);

        String words = TextUtils.words(message);
        boolean followUp = context.intent() != null && !IntentTypes.GENERAL_HELP.equals(context.intent())
                && (FOLLOW_UP.matcher(words).find() || (place.isPresent() && words.split(" ").length <= 4));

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
        } else {
            intent = IntentTypes.GENERAL_HELP;
            understoodBy = "KEYWORD";
        }

        String placeText = null;
        if (place.isEmpty()) {
            placeText = llm.map(LlmReading::location).filter(l -> appearsIn(l, message)).orElseGet(() -> {
                Matcher m = PLACE_AFTER_PREPOSITION.matcher(message);
                return m.find() ? m.group(1) : null;
            });
        }

        IntentFallbackParser.TimeScope timeScope = time.orElse(followUp ? context.timeScope() : null);
        if (IntentTypes.SIMULATION_PROPOSE.equals(intent) && IntentTypes.SIMULATION_PROPOSE.equals(context.intent())) {
            if (adjustments.isEmpty() && context.adjustments() != null) {
                adjustments = new LinkedHashMap<>(context.adjustments());
            }
            hours = hours != null ? hours : context.hours();
        }
        return new ParsedQuery(intent, timeScope, place.orElse(null), placeText, parser.extractSessionId(message), hours,
                adjustments, understoodBy);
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
}
