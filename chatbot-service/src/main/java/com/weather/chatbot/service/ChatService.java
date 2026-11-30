package com.weather.chatbot.service;

import com.weather.chatbot.dto.request.CreateConversationRequest;
import com.weather.chatbot.dto.request.SendMessageRequest;
import com.weather.chatbot.dto.response.ChatMessageResponse;
import com.weather.chatbot.dto.response.ChatReplyResponse;
import com.weather.chatbot.dto.response.ConversationResponse;
import com.weather.security.jwt.JwtUserPrincipal;

import java.util.List;

/**
 * Nghiệp vụ trợ lý chatbot (Module 4): quản lý hội thoại, truy xuất số liệu thật, đề xuất & xác nhận mô phỏng.
 */
public interface ChatService {

    /**
     * Lấy danh sách hội thoại của người dùng theo thứ tự mới nhất trước.
     */
    List<ConversationResponse> listConversations(String userId);

    /**
     * Tạo hội thoại mới cho người dùng.
     */
    ConversationResponse createConversation(String userId, CreateConversationRequest request);

    /**
     * Lấy toàn bộ tin nhắn trong một hội thoại thuộc về người dùng.
     */
    List<ChatMessageResponse> getMessages(String userId, String conversationId);

    /**
     * Xóa hội thoại và toàn bộ tin nhắn liên quan của người dùng.
     */
    void deleteConversation(String userId, String conversationId);

    /**
     * Xử lý tin nhắn người dùng gửi lên: phân tích ý định, lấy dữ liệu thật (hoặc đề xuất thẻ xác nhận mô phỏng),
     * sinh câu trả lời và lưu vào MongoDB.
     */
    ChatReplyResponse sendMessage(JwtUserPrincipal user, String bearerToken, String conversationId, SendMessageRequest request);

    /**
     * Người dùng bấm xác nhận chạy mô phỏng trên thẻ đề xuất: kiểm tra quyền RESEARCHER/ADMIN, tạo kịch bản,
     * chạy phiên mô phỏng, chờ hoàn thành (trong ngưỡng thời gian cấu hình) và trả kết quả tóm tắt.
     */
    ChatMessageResponse confirmAction(JwtUserPrincipal user, String bearerToken, String conversationId, String messageId);

    /**
     * Người dùng bấm hủy thẻ đề xuất mô phỏng.
     */
    ChatMessageResponse cancelAction(JwtUserPrincipal user, String bearerToken, String conversationId, String messageId);
}
