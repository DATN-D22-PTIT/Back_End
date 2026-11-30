package com.weather.chatbot.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

/**
 * Thông tin tóm tắt một hội thoại chatbot.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ConversationResponse {

    private String id;
    private String title;
    private String lastIntent;
    private Instant createdAt;
    private Instant updatedAt;
}
