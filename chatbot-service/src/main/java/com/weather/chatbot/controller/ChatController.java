package com.weather.chatbot.controller;

import com.weather.chatbot.constant.ApiPaths;
import com.weather.chatbot.constant.MessageKeys;
import com.weather.chatbot.dto.request.CreateConversationRequest;
import com.weather.chatbot.dto.request.SendMessageRequest;
import com.weather.chatbot.dto.response.ChatMessageResponse;
import com.weather.chatbot.dto.response.ChatReplyResponse;
import com.weather.chatbot.dto.response.ConversationResponse;
import com.weather.chatbot.service.ChatService;
import com.weather.commons.exception.AppException;
import com.weather.commons.dto.ApiResponse;
import com.weather.security.jwt.JwtUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Controller REST cho Module 4 (Trợ lý chatbot thời tiết & mô phỏng).
 */
@RestController
@RequestMapping(ApiPaths.BASE)
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;

    @GetMapping("/conversations")
    public ApiResponse<List<ConversationResponse>> listConversations(Authentication authentication) {
        return ApiResponse.ok(chatService.listConversations(requirePrincipal(authentication).userId()));
    }

    @PostMapping("/conversations")
    public ApiResponse<ConversationResponse> createConversation(
            Authentication authentication,
            @Valid @RequestBody(required = false) CreateConversationRequest request) {
        return ApiResponse.ok(chatService.createConversation(requirePrincipal(authentication).userId(), request));
    }

    @GetMapping("/conversations/{id}/messages")
    public ApiResponse<List<ChatMessageResponse>> getMessages(
            Authentication authentication,
            @PathVariable("id") String conversationId) {
        return ApiResponse.ok(chatService.getMessages(requirePrincipal(authentication).userId(), conversationId));
    }

    @DeleteMapping("/conversations/{id}")
    public ApiResponse<Void> deleteConversation(
            Authentication authentication,
            @PathVariable("id") String conversationId) {
        chatService.deleteConversation(requirePrincipal(authentication).userId(), conversationId);
        return ApiResponse.ok(null);
    }

    @PostMapping("/conversations/{id}/messages")
    public ApiResponse<ChatReplyResponse> sendMessage(
            Authentication authentication,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String bearerToken,
            @PathVariable("id") String conversationId,
            @Valid @RequestBody SendMessageRequest request) {
        return ApiResponse.ok(chatService.sendMessage(requirePrincipal(authentication), bearerToken, conversationId, request));
    }

    @PostMapping("/conversations/{id}/messages/{messageId}/confirm")
    public ApiResponse<ChatMessageResponse> confirmAction(
            Authentication authentication,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String bearerToken,
            @PathVariable("id") String conversationId,
            @PathVariable("messageId") String messageId) {
        return ApiResponse.ok(chatService.confirmAction(requirePrincipal(authentication), bearerToken, conversationId, messageId));
    }

    @PostMapping("/conversations/{id}/messages/{messageId}/cancel")
    public ApiResponse<ChatMessageResponse> cancelAction(
            Authentication authentication,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String bearerToken,
            @PathVariable("id") String conversationId,
            @PathVariable("messageId") String messageId) {
        return ApiResponse.ok(chatService.cancelAction(requirePrincipal(authentication), bearerToken, conversationId, messageId));
    }

    private JwtUserPrincipal requirePrincipal(Authentication authentication) {
        if (authentication != null && authentication.getPrincipal() instanceof JwtUserPrincipal principal) {
            return principal;
        }
        throw AppException.unauthorized(MessageKeys.UNAUTHORIZED);
    }
}
