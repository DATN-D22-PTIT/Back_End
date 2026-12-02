package com.weather.chatbot.client;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Giao tiếp với máy chủ Ollama cục bộ (chạy Qwen2.5-3B) để hiểu câu hỏi và diễn đạt câu trả lời.
 */
public interface OllamaClient {

    /**
     * Kiểm tra Ollama có đang sẵn sàng không.
     */
    boolean isAvailable();

    /**
     * Gọi /api/chat với các ví dụ mẫu, buộc đầu ra theo JSON schema; empty nếu Ollama chưa bật hoặc lỗi.
     */
    Optional<String> chatJson(String systemPrompt, List<String[]> examples, String userPrompt, Map<String, Object> schema);
}
