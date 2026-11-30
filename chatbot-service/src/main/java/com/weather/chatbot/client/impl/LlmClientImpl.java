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
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", llm.getModel());
        body.put("temperature", llm.getTemperature());
        body.put("max_tokens", llm.getMaxTokens());
        if (llm.getReasoningEffort() != null && !llm.getReasoningEffort().isBlank()) {
            body.put("reasoning_effort", llm.getReasoningEffort());
        }
        body.put("messages", List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        try {
            Map<String, Object> response = llmRestClient.post()
                    .uri("/chat/completions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + llm.getApiKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(MAP_TYPE);
            return Optional.ofNullable(contentOf(response)).map(s -> THINK_BLOCK.matcher(s).replaceAll("").trim())
                    .filter(s -> !s.isEmpty());
        } catch (RestClientResponseException ex) {
            // Không ghi nội dung phản hồi (có thể chứa thông tin tài khoản); chỉ mã trạng thái.
            pause("HTTP " + ex.getStatusCode().value());
        } catch (Exception ex) {
            Throwable root = ex;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            pause(ex.getClass().getSimpleName() + ": " + root.getClass().getSimpleName() + " " + root.getMessage());
        }
        return Optional.empty();
    }

    private void pause(String reason) {
        pausedUntil = System.currentTimeMillis() + props.getLlm().getCooldown().toMillis();
        log.warn("Không gọi được LLM ngoài ({}), dùng câu mẫu trong {}s", reason, props.getLlm().getCooldown().toSeconds());
    }

    private String contentOf(Map<String, Object> response) {
        if (response != null && response.get("choices") instanceof List<?> choices && !choices.isEmpty()
                && choices.get(0) instanceof Map<?, ?> choice && choice.get("message") instanceof Map<?, ?> message
                && message.get("content") instanceof String content) {
            return content;
        }
        return null;
    }
}
