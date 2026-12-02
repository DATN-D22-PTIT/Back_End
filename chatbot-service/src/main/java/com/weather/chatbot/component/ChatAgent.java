package com.weather.chatbot.component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.constant.AgentTools;
import com.weather.chatbot.constant.AnswerPrompt;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.model.ChatMessage;
import com.weather.chatbot.model.PendingSimulationAction;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Agent trả lời câu hỏi: LLM tự hiểu ý và chọn công cụ (thời tiết, so với hôm qua, không khí, cảnh báo / bão / lũ, mô phỏng),
 * code chạy công cụ bằng token người dùng rồi trả số liệu thật cho LLM viết câu trả lời. Luật nằm trong prompt
 * (prompts/agent-system.md), không phải if/else theo từng câu hỏi. Câu trả lời cuối bị loại nếu có số không đến từ công cụ,
 * câu hỏi hoặc hội thoại; mọi lỗi / hết hạn mức đều trả empty để chatbot lùi về luồng luật + câu mẫu.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatAgent {

    private static final int MAX_TOOL_RESULT_CHARS = 6000;

    /** Câu trả lời cuối kèm thẻ mô phỏng (nếu có), ý định của công cụ đầu tiên và danh sách công cụ đã gọi. */
    public record Result(String content, PendingSimulationAction action, String intent, List<String> tools) {
    }

    private final LlmClient llm;
    private final AgentPrompt prompt;
    private final AgentToolExecutor executor;
    private final ReplyComposer composer;
    private final AppProperties props;
    private final ObjectMapper objectMapper;

    public boolean enabled() {
        return props.getChat().getAgent().isEnabled() && llm.available();
    }

    public Optional<Result> run(JwtUserPrincipal user, String bearerToken, List<ChatMessage> history, String question,
                                String locale) {
        if (!enabled()) {
            return Optional.empty();
        }
        try {
            return converse(user, bearerToken, history, question, locale);
        } catch (Exception ex) {
            log.warn("Agent lỗi, dùng luồng dự phòng: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private Optional<Result> converse(JwtUserPrincipal user, String bearerToken, List<ChatMessage> history, String question,
                                      String locale) throws Exception {
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", prompt.system(locale)));
        StringBuilder evidence = new StringBuilder(question);
        int from = Math.max(0, history.size() - props.getChat().getAgent().getHistoryMessages());
        for (ChatMessage m : history.subList(from, history.size())) {
            if (m.getContent() != null && !m.getContent().isBlank()) {
                messages.add(Map.of("role", ChatRolesMapper.toApi(m.getRole()), "content", m.getContent()));
                evidence.append('\n').append(m.getContent());
            }
        }
        messages.add(Map.of("role", "user", "content", question));

        List<String> toolNames = new ArrayList<>();
        StringBuilder toolResults = new StringBuilder();
        PendingSimulationAction action = null;
        String intent = null;
        for (int step = 0; step < props.getChat().getAgent().getMaxSteps(); step++) {
            Optional<LlmClient.Turn> next = llm.chat(messages, AgentTools.DEFINITIONS);
            if (next.isEmpty()) {
                return Optional.empty();
            }
            LlmClient.Turn turn = next.get();
            if (turn.toolCalls().isEmpty()) {
                return finish(turn.content(), action, intent, toolNames, evidence.toString());
            }

            List<Map<String, Object>> calls = new ArrayList<>();
            for (LlmClient.ToolCall c : turn.toolCalls()) {
                calls.add(Map.of("id", c.id(), "type", "function",
                        "function", Map.of("name", c.name(), "arguments", c.arguments())));
            }
            Map<String, Object> assistant = new LinkedHashMap<>();
            assistant.put("role", "assistant");
            assistant.put("content", turn.content());
            assistant.put("tool_calls", calls);
            messages.add(assistant);

            for (LlmClient.ToolCall c : turn.toolCalls()) {
                AgentToolExecutor.Outcome outcome = executor.execute(c.name(), parseArguments(c.arguments()), user,
                        bearerToken, locale);
                toolNames.add(c.name());
                if (intent == null) {
                    intent = outcome.intent();
                }
                if (outcome.action() != null) {
                    action = outcome.action();
                }
                String json = objectMapper.writeValueAsString(outcome.content());
                if (json.length() > MAX_TOOL_RESULT_CHARS) {
                    json = json.substring(0, MAX_TOOL_RESULT_CHARS);
                }
                evidence.append('\n').append(json);
                toolResults.append(c.name()).append(": ").append(json).append('\n');
                messages.add(Map.of("role", "tool", "tool_call_id", c.id(), "content", json));
            }

            // Số liệu đã có: nhờ model viết văn (mạnh tiếng Việt hơn model điều phối) viết câu trả lời; không dùng được thì
            // để model điều phối tự viết ở vòng sau.
            if (props.getChat().getAgent().isWriterEnabled()) {
                Optional<String> written = llm.complete(AnswerPrompt.system(locale),
                        writerInput(question, history, toolResults.toString()));
                if (written.isPresent()) {
                    Optional<Result> result = finish(written.get(), action, intent, toolNames, evidence.toString());
                    if (result.isPresent()) {
                        return result;
                    }
                }
            }
        }
        log.warn("Agent vượt {} vòng gọi công cụ, dùng luồng dự phòng", props.getChat().getAgent().getMaxSteps());
        return Optional.empty();
    }

    private Optional<Result> finish(String content, PendingSimulationAction action, String intent, List<String> tools,
                                    String evidence) {
        String text = content == null ? "" : content.trim();
        if (text.isEmpty() && action != null) {
            text = composer.text("chat.reply.sim.cardReady", "vi");
        }
        if (text.isEmpty() || text.length() > props.getLlm().getMaxAnswerChars() || text.contains("```")
                || !AnswerWriter.supported(text, evidence) || AnswerWriter.opinionated(text)
                || (tools.isEmpty() && AnswerWriter.claimsNoData(text))) {
            log.warn("Bỏ câu trả lời của agent (trống, quá dài, số không đến từ công cụ, nhận xét chủ quan hoặc nói 'không có dữ "
                    + "liệu' khi chưa tra): {}", text);
            return Optional.empty();
        }
        return Optional.of(new Result(text, action, intent == null ? IntentTypes.GENERAL_HELP : intent, List.copyOf(tools)));
    }

    /** Đầu vào cho model viết văn: vài lượt hội thoại gần nhất, câu hỏi và kết quả công cụ. */
    private String writerInput(String question, List<ChatMessage> history, String toolResults) {
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, history.size() - 4);
        if (from < history.size()) {
            sb.append("Hội thoại trước đó:\n");
            for (ChatMessage m : history.subList(from, history.size())) {
                sb.append("ASSISTANT".equals(m.getRole()) ? "Trợ lý: " : "Người dùng: ").append(m.getContent()).append('\n');
            }
            sb.append('\n');
        }
        return sb.append("Câu hỏi hiện tại: ").append(question).append("\n\nBẢNG SỐ LIỆU (kết quả công cụ, JSON):\n")
                .append(toolResults).toString();
    }

    private JsonNode parseArguments(String arguments) {
        try {
            JsonNode node = objectMapper.readTree(arguments);
            return node != null && node.isObject() ? node : objectMapper.createObjectNode();
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }

    /** Đổi vai trò lưu trong database (USER / ASSISTANT) sang vai trò của API. */
    private static final class ChatRolesMapper {
        static String toApi(String role) {
            return "ASSISTANT".equals(role) ? "assistant" : "user";
        }
    }
}
