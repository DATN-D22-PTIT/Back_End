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

    /**
     * Gọi /api/chat kèm danh sách công cụ (model agent đã fine-tune, xem ai-training/chatbot): trả lệnh gọi công cụ hoặc văn
     * bản model trả; empty nếu Ollama chưa bật, chưa có model hoặc lỗi.
     */
    Optional<LlmClient.Turn> chatTools(String model, List<Map<String, Object>> messages, List<Map<String, Object>> tools);
}
