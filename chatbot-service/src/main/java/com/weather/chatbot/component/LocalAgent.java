package com.weather.chatbot.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.client.OllamaClient;
import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.constant.AgentTools;
import com.weather.chatbot.constant.ChatRoles;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.model.ChatMessage;
import com.weather.chatbot.util.TextUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Agent dự phòng chạy trên Ollama (Qwen2.5-3B fine-tune, ai-training/chatbot) khi LLM ngoài không dùng được. Model nhận cùng
 * prompt hệ thống và danh sách công cụ như agent chính nhưng <b>chỉ</b> được: chọn một công cụ + tham số, hoặc trả đúng một
 * trong các câu mẫu {@link #REPLY_KEYS} (đích huấn luyện của câu không gọi công cụ). Mọi văn bản khác của model bị bỏ; số liệu
 * và câu trả lời do luồng luật lấy / viết (RuleBasedResponder). Địa danh model đưa ra phải có trong câu hỏi hoặc hội thoại.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LocalAgent {

    public static final String UNDERSTOOD_BY = "LOCAL_AGENT";

    public static final String ASK_PLACE = "chat.reply.askPlace";

    /** Câu mẫu model được phép trả khi không gọi công cụ (khớp prepare_data.py ở ai-training/chatbot). */
    public static final List<String> REPLY_KEYS = List.of(ASK_PLACE, "chat.reply.offTopic", "chat.reply.help",
            "chat.reply.askComparePlaces", "chat.reply.askTime", "chat.reply.noBasis");

    /** Kết quả: hoặc câu hỏi đã hiểu (parsed), hoặc khóa câu mẫu (replyKey). */
    public record Reading(QueryUnderstanding.ParsedQuery parsed, String replyKey) {
    }

    private final OllamaClient ollamaClient;
    private final AgentPrompt prompt;
    private final ReplyComposer composer;
    private final AppProperties props;
    private final ObjectMapper objectMapper;
    private final IntentFallbackParser parser;
    private final ProvinceGazetteer gazetteer;

    /** Empty nếu tắt, không phải tiếng Việt (model chỉ học tiếng Việt), Ollama / model chưa có, hoặc model trả gì khác. */
    public Optional<Reading> read(List<ChatMessage> history, String question, String lastIntent, String locale) {
        AppProperties.Agent cfg = props.getChat().getAgent();
        if (!cfg.isLocalEnabled() || !"vi".equalsIgnoreCase(locale)) {
            return Optional.empty();
        }
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", prompt.system("vi")));
        StringBuilder context = new StringBuilder(question);
        int from = Math.max(0, history.size() - cfg.getHistoryMessages());
        for (ChatMessage m : history.subList(from, history.size())) {
            if (m.getContent() != null && !m.getContent().isBlank()) {
                messages.add(Map.of("role", ChatRoles.ASSISTANT.equals(m.getRole()) ? "assistant" : "user",
                        "content", m.getContent()));
                context.append('\n').append(m.getContent());
            }
        }
        messages.add(Map.of("role", "user", "content", question));

        Optional<LlmClient.Turn> turn = ollamaClient.chatTools(cfg.getLocalModel(), messages, AgentTools.DEFINITIONS);
        if (turn.isEmpty()) {
            return Optional.empty();
        }
        if (turn.get().toolCalls().isEmpty()) {
            // Model hỏi lại địa điểm trong khi câu đã nói rõ tỉnh / thành: đọc sai câu, để luồng luật xử lý.
            return replyKey(turn.get().content())
                    .filter(key -> !ASK_PLACE.equals(key) || gazetteer.find(question).isEmpty())
                    .map(key -> new Reading(null, key));
        }
        LlmClient.ToolCall call = turn.get().toolCalls().get(0);
        return parse(call.name(), arguments(call.arguments()), context.toString(), question, lastIntent)
                .map(p -> new Reading(p, null));
    }

    /** Khóa câu mẫu nếu văn bản của model đúng là một câu mẫu (so theo chữ, bỏ dấu câu / khoảng trắng). */
    private Optional<String> replyKey(String text) {
        String said = TextUtils.words(text);
        for (String key : REPLY_KEYS) {
            if (!said.isEmpty() && said.equals(TextUtils.words(composer.text(key, "vi")))) {
                return Optional.of(key);
            }
        }
        log.debug("Agent cục bộ trả văn bản ngoài câu mẫu, bỏ: {}", text);
        return Optional.empty();
    }

    private Optional<QueryUnderstanding.ParsedQuery> parse(String tool, JsonNode args, String context, String question,
                                                           String lastIntent) {
        String place = text(args, "place");
        if (!place.isEmpty() && !appearsIn(place, context)) {
            log.debug("Agent cục bộ đưa địa danh '{}' không có trong hội thoại, bỏ", place);
            return Optional.empty();
        }
        String placeText = place.isEmpty() ? null : place;
        Map<String, Double> adjustments = new LinkedHashMap<>();
        Integer hours = null;
        boolean sustained = false;
        IntentFallbackParser.TimeScope scope = null;
        String sessionId = null;
        String intent;
        if (parser.asksSimulationEffect(lastIntent, question)) {
            // Đang nói về kết quả mô phỏng: câu hỏi ảnh hưởng / thay đổi đọc kết quả phiên, dù model chọn công cụ nào.
            return Optional.of(new QueryUnderstanding.ParsedQuery(IntentTypes.SIMULATION_EXPLAIN, null, null, placeText, null,
                    null, adjustments, UNDERSTOOD_BY, false));
        }
        switch (tool) {
            case AgentTools.GET_WEATHER -> {
                String when = text(args, "when");
                // Câu nói rõ mốc thời gian ("3 ngày tới", "ngày kia") thì theo câu, không theo model.
                scope = parser.detectTimeScope(question).orElse(switch (when) {
                    case "tomorrow" -> IntentFallbackParser.TimeScope.TOMORROW;
                    case "day_after_tomorrow" -> IntentFallbackParser.TimeScope.DAY_AFTER_TOMORROW;
                    case "week" -> IntentFallbackParser.TimeScope.MULTI_DAY;
                    default -> IntentFallbackParser.TimeScope.TODAY;
                });
                intent = scope == IntentFallbackParser.TimeScope.MULTI_DAY
                        ? IntentTypes.WEATHER_FORECAST_DAILY : IntentTypes.WEATHER_FORECAST_HOURLY;
            }
            case AgentTools.COMPARE_YESTERDAY -> intent = IntentTypes.WEATHER_COMPARE_YESTERDAY;
            case AgentTools.GET_AIR_QUALITY -> intent = IntentTypes.AIR_QUALITY;
            case AgentTools.GET_HAZARDS -> intent = switch (text(args, "kind")) {
                case "storms" -> IntentTypes.STORMS;
                case "floods" -> IntentTypes.FLOODS;
                // Model chọn cảnh báo chung nhưng câu hỏi đích danh bão / lũ thì trả đúng loại đó.
                default -> parser.namedHazard(question).orElse(IntentTypes.ADVISORIES);
            };
            case AgentTools.PROPOSE_SIMULATION -> {
                if (parser.continuesSimulationResult(lastIntent, question)) {
                    intent = IntentTypes.SIMULATION_EXPLAIN;
                    break;
                }
                intent = IntentTypes.SIMULATION_PROPOSE;
                // Khoảng giá trị / giới hạn giờ / quyền do SimulationProposer kiểm; người dùng còn phải bấm xác nhận thẻ.
                for (String key : AgentTools.SIMULATION_PARAMS.keySet()) {
                    JsonNode v = args.path(key);
                    if (v.isNumber() && v.asDouble() != 0) {
                        adjustments.put(key, v.asDouble());
                    }
                }
                hours = args.path("hours").isInt() ? args.path("hours").asInt() : null;
                // Model bỏ sót nhưng câu nói rõ "duy trì / liên tục / giữ nguyên..." thì vẫn là SUSTAINED (cùng luật với luồng luật).
                sustained = args.path("sustained").asBoolean(false) || parser.asksSustained(question);
            }
            case AgentTools.EXPLAIN_SIMULATION -> {
                intent = IntentTypes.SIMULATION_EXPLAIN;
                sessionId = text(args, "session_id").isEmpty() ? null : text(args, "session_id");
            }
            default -> {
                log.debug("Agent cục bộ gọi công cụ không có: {}", tool);
                return Optional.empty();
            }
        }
        return Optional.of(new QueryUnderstanding.ParsedQuery(intent, scope, null, placeText, sessionId, hours, adjustments,
                UNDERSTOOD_BY, sustained));
    }

    /** Địa danh phải thật sự có trong câu hỏi / hội thoại (chặn model tự điền địa điểm). */
    private static boolean appearsIn(String place, String context) {
        String needle = TextUtils.words(place);
        return !needle.isEmpty() && (" " + TextUtils.words(context) + " ").contains(" " + needle + " ");
    }

    private JsonNode arguments(String json) {
        try {
            JsonNode node = objectMapper.readTree(json);
            return node != null && node.isObject() ? node : objectMapper.createObjectNode();
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    private static String text(JsonNode args, String key) {
        return args.path(key).isTextual() ? args.path(key).asText().trim() : "";
    }
}
