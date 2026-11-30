package com.weather.chatbot.dto.request;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Yêu cầu tạo hội thoại chatbot mới.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateConversationRequest {

    @Size(max = 120, message = "Tiêu đề hội thoại không được vượt quá 120 ký tự")
    private String title;
}
