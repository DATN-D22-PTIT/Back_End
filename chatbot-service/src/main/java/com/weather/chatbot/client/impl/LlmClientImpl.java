package com.weather.chatbot.client.impl;

import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Triển khai {@link LlmClient} gọi POST {base-url}/chat/completions. */
@Slf4j
@Component
@RequiredArgsConstructor
public class LlmClientImpl implements LlmClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final Pattern THINK_BLOCK = Pattern.compile("(?s)<think>.*?</think>");
    private static final Duration MAX_PAUSE = Duration.ofMinutes(2);

    private final RestClient llmRestClient;
    private final AppProperties props;

    /** Thời điểm (ms) được phép gọi lại sau lỗi; tránh mỗi câu hỏi lại chờ hết timeout. */
    private volatile long pausedUntil;

    @Override
    public boolean available() {
        AppProperties.Llm llm = props.getLlm();
        return llm.isEnabled() && llm.getApiKey() != null && !llm.getApiKey().isBlank()
                && System.currentTimeMillis() >= pausedUntil;
    }

    @Override
    public Optional<String> complete(String systemPrompt, String userPrompt) {
        if (!available()) {
            return Optional.empty();
        }
        AppProperties.Llm llm = props.getLlm();
        Map<String, Object> body = body(llm.getModel(), llm.getTemperature(), llm.getMaxTokens(), llm.getReasoningEffort());
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        return post(body).map(this::message).map(m -> m.get("content")).filter(c -> c instanceof String)
                .map(c -> THINK_BLOCK.matcher((String) c).replaceAll("").trim()).filter(s -> !s.isEmpty());
    }

    @Override
    public Optional<Turn> chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        if (!available()) {
            return Optional.empty();
        }
        AppProperties.Llm llm = props.getLlm();
        Map<String, Object> body = body(llm.getAgentModel(), llm.getAgentTemperature(), llm.getAgentMaxTokens(),
                llm.getAgentReasoningEffort());
        body.put("messages", messages);
        body.put("tools", tools);
        body.put("tool_choice", "auto");
        return post(body).map(this::message).map(m -> {
            String content = m.get("content") instanceof String s ? THINK_BLOCK.matcher(s).replaceAll("").trim() : "";
            List<ToolCall> calls = new ArrayList<>();
            if (m.get("tool_calls") instanceof List<?> raw) {
                for (Object o : raw) {
                    if (o instanceof Map<?, ?> call && call.get("function") instanceof Map<?, ?> fn
                            && fn.get("name") instanceof String name) {
                        Object args = fn.get("arguments");
                        calls.add(new ToolCall(String.valueOf(call.get("id")), name, args == null ? "{}" : args.toString()));
                    }
                }
            }
            return new Turn(content, calls);
        });
    }

    private Map<String, Object> body(String model, double temperature, int maxTokens, String reasoningEffort) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("temperature", temperature);
        body.put("max_tokens", maxTokens);
        if (reasoningEffort != null && !reasoningEffort.isBlank()) {
            body.put("reasoning_effort", reasoningEffort);
        }
        return body;
    }

    private Optional<Map<String, Object>> post(Map<String, Object> body) {
        try {
            Map<String, Object> response = llmRestClient.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + props.getLlm().getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(MAP_TYPE);
            return Optional.ofNullable(response);
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            if (status == 400) {
                // Một lượt model sinh sai định dạng (vd. lệnh gọi công cụ hỏng): bỏ lượt này, không tạm dừng cả dịch vụ.
                log.warn("LLM ngoài từ chối một yêu cầu (HTTP 400)");
            } else {
                pause("HTTP " + status, retryAfter(ex));
            }
        } catch (Exception ex) {
            Throwable root = ex;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            pause(ex.getClass().getSimpleName() + ": " + root.getClass().getSimpleName() + " " + root.getMessage(), null);
        }
        return Optional.empty();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> message(Map<String, Object> response) {
        if (response.get("choices") instanceof List<?> choices && !choices.isEmpty()
                && choices.get(0) instanceof Map<?, ?> choice && choice.get("message") instanceof Map<?, ?> message) {
            return (Map<String, Object>) message;
        }
        return Map.of();
    }

    /** Thời gian nhà cung cấp yêu cầu chờ (header retry-after, giây); null nếu không có / không đọc được. */
    private Duration retryAfter(RestClientResponseException ex) {
        String value = ex.getResponseHeaders() == null ? null : ex.getResponseHeaders().getFirst("retry-after");
        try {
            return value == null ? null : Duration.ofSeconds((long) Math.ceil(Double.parseDouble(value)));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void pause(String reason, Duration requested) {
        Duration wait = requested == null ? props.getLlm().getCooldown() : requested;
        if (wait.compareTo(MAX_PAUSE) > 0) {
            wait = MAX_PAUSE;
        }
        pausedUntil = System.currentTimeMillis() + wait.toMillis();
        // Không ghi nội dung phản hồi (có thể chứa thông tin tài khoản); chỉ mã trạng thái.
        log.warn("Không gọi được LLM ngoài ({}), dùng cách dự phòng trong {}s", reason, wait.toSeconds());
    }
}
