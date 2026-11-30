package com.weather.chatbot.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Yêu cầu gửi tin nhắn tới trợ lý chatbot.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SendMessageRequest {

    @NotBlank(message = "Nội dung tin nhắn không được để trống")
    @Size(max = 2000, message = "Nội dung tin nhắn quá dài")
    private String message;

    /**
     * Ngôn ngữ mong muốn phản hồi ("vi" hoặc "en"), mặc định "vi".
     */
    private String locale;
}
