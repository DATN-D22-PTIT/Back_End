package com.weather.chatbot.client;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Client gọi LLM ngoài theo chuẩn OpenAI-compatible (Groq, OpenRouter, Gemini...). Hai cách dùng: viết câu trả lời từ bảng
 * số liệu ({@link #complete}) và điều phối bằng công cụ ({@link #chat}). Khóa API chỉ lấy từ biến môi trường; khi chưa có
 * khóa, bị tắt hoặc đang tạm dừng sau lỗi / vượt hạn mức thì chatbot dùng cách dự phòng.
 */
public interface LlmClient {

    /** Một lệnh gọi công cụ do model yêu cầu; arguments là chuỗi JSON. */
    record ToolCall(String id, String name, String arguments) {
    }

    /** Một lượt trả lời của model: văn bản cuối (có thể rỗng) hoặc danh sách công cụ cần gọi. */
    record Turn(String content, List<ToolCall> toolCalls) {
    }

    /** true nếu có thể gọi ngay (đã bật, có khóa, không trong thời gian tạm dừng sau lỗi / vượt hạn mức). */
    boolean available();

    /** Gửi một lượt hội thoại; empty nếu lỗi, hết hạn mức hoặc phản hồi trống. Lỗi không bao giờ ném ra ngoài. */
    Optional<String> complete(String systemPrompt, String userPrompt);

    /**
     * Một bước của vòng điều phối bằng công cụ: gửi toàn bộ tin nhắn (system, hội thoại, kết quả công cụ) cùng danh sách
     * công cụ; empty nếu lỗi hoặc vượt hạn mức.
     */
    Optional<Turn> chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools);
}
