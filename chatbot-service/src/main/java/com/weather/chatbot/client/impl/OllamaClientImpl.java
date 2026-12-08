package com.weather.chatbot.client.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.client.OllamaClient;
import com.weather.chatbot.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Triển khai {@link OllamaClient} gọi HTTP tới Ollama (/api/tags, /api/chat).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OllamaClientImpl implements OllamaClient {

    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RestClient ollamaRestClient;
    private final AppProperties props;
    private final ObjectMapper objectMapper;

    @Override
    public boolean isAvailable() {
        try {
            Map<String, Object> body = ollamaRestClient.get()
                    .uri("/api/tags")
                    .retrieve()
                    .body(MAP_TYPE);
            return body != null;
        } catch (Exception ex) {
            log.debug("Ollama chưa sẵn sàng: {}", ex.getMessage());
            return false;
        }
    }

    @Override
    public Optional<String> chatJson(String systemPrompt, List<String[]> examples, String userPrompt,
                                     Map<String, Object> schema) {
        List<Map<String, String>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt));
        for (String[] example : examples) {
            messages.add(Map.of("role", "user", "content", example[0]));
            messages.add(Map.of("role", "assistant", "content", example[1]));
        }
        messages.add(Map.of("role", "user", "content", userPrompt));
        try {
            Map<String, Object> response = ollamaRestClient.post()
                    .uri("/api/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "model", props.getOllama().getModel(),
                            "messages", messages,
                            "stream", false,
                            "format", schema,
                            "keep_alive", props.getOllama().getKeepAlive(),
                            "options", Map.of(
                                    "temperature", 0,
                                    "num_predict", props.getOllama().getNumPredict(),
                                    "num_ctx", props.getOllama().getNumCtx())))
                    .retrieve()
                    .body(MAP_TYPE);
            if (response != null && response.get("message") instanceof Map<?, ?> message
                    && message.get("content") instanceof String content && !content.isBlank()) {
                return Optional.of(content);
            }
            return Optional.empty();
        } catch (Exception ex) {
            log.warn("Không gọi được Ollama (/api/chat), chỉ dùng từ khóa: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public Optional<LlmClient.Turn> chatTools(String model, List<Map<String, Object>> messages,
                                              List<Map<String, Object>> tools) {
        try {
            Map<String, Object> response = ollamaRestClient.post()
                    .uri("/api/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "model", model,
                            "messages", messages,
                            "tools", tools,
                            "stream", false,
                            "keep_alive", props.getOllama().getKeepAlive(),
                            "options", Map.of("temperature", 0)))
                    .retrieve()
                    .body(MAP_TYPE);
            if (response == null || !(response.get("message") instanceof Map<?, ?> message)) {
                return Optional.empty();
            }
            String content = message.get("content") instanceof String s ? s.trim() : "";
            List<LlmClient.ToolCall> calls = new ArrayList<>();
            if (message.get("tool_calls") instanceof List<?> raw) {
                for (Object o : raw) {
                    if (o instanceof Map<?, ?> call && call.get("function") instanceof Map<?, ?> fn
                            && fn.get("name") instanceof String name) {
                        // Ollama trả arguments dạng object; đổi sang chuỗi JSON như LLM ngoài.
                        Object args = fn.get("arguments");
                        String json = args == null ? "{}" : objectMapper.writeValueAsString(args);
                        calls.add(new LlmClient.ToolCall("local-" + calls.size(), name, json));
                    }
                }
            }
            return Optional.of(new LlmClient.Turn(content, calls));
        } catch (Exception ex) {
            log.warn("Không gọi được model agent cục bộ '{}' trên Ollama: {}", model, ex.getMessage());
            return Optional.empty();
        }
    }
}
