package com.weather.chatbot.client;

import java.util.Optional;

/**
 * Client gọi LLM ngoài theo chuẩn OpenAI-compatible (Groq, OpenRouter, Gemini...) để viết câu trả lời tự nhiên.
 * Khóa API chỉ lấy từ biến môi trường; khi chưa có khóa, bị tắt hoặc đang tạm dừng sau lỗi thì chatbot dùng câu mẫu.
 */
public interface LlmClient {

    /** true nếu có thể gọi ngay (đã bật, có khóa, không trong thời gian tạm dừng sau lỗi / vượt hạn mức). */
    boolean available();

    /** Gửi một lượt hội thoại; empty nếu lỗi, hết hạn mức hoặc phản hồi trống. Lỗi không bao giờ ném ra ngoài. */
    Optional<String> complete(String systemPrompt, String userPrompt);
}
