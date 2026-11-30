package com.weather.chatbot.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Kết quả trả về sau khi người dùng gửi tin nhắn hoặc xác nhận thao tác.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatReplyResponse {

    private ConversationResponse conversation;
    private ChatMessageResponse userMessage;
    private ChatMessageResponse assistantMessage;
}
