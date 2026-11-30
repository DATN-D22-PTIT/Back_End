package com.weather.chatbot.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Map;

/**
 * Thông tin một tin nhắn trong hội thoại chatbot.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatMessageResponse {

    private String id;
    private String conversationId;
    private String role;
    private String content;
    private String intent;
    private Map<String, Object> metadata;
    private PendingActionResponse pendingAction;
    private Instant createdAt;
}
