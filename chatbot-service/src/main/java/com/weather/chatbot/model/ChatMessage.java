package com.weather.chatbot.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

/**
 * Một tin nhắn trong hội thoại chatbot.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "chat_messages")
public class ChatMessage {

    @Id
    private String id;

    private String conversationId;

    /**
     * Vai trò: USER hoặc ASSISTANT (xem {@link com.weather.chatbot.constant.ChatRoles}).
     */
    private String role;

    private String content;

    private String intent;

    /**
     * Dữ liệu nguồn thực tế đã dùng để tổng hợp câu trả lời (nếu có).
     */
    private Map<String, Object> metadata;

    /**
     * Thao tác mô phỏng chờ người dùng xác nhận (nếu tin nhắn là đề xuất chạy mô phỏng).
     */
    private PendingSimulationAction pendingAction;

    private Instant createdAt;
}
