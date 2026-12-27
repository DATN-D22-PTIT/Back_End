package com.weather.chatbot.service.impl;

import com.weather.chatbot.component.SimulationProposer;
import com.weather.chatbot.component.ChatAgent;
import com.weather.chatbot.component.RuleBasedResponder;
import com.weather.chatbot.component.SimulationActionRunner;
import com.weather.chatbot.constant.ChatRoles;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.constant.MessageKeys;
import com.weather.chatbot.dto.request.CreateConversationRequest;
import com.weather.chatbot.dto.request.SendMessageRequest;
import com.weather.chatbot.dto.response.ChatMessageResponse;
import com.weather.chatbot.dto.response.ChatReplyResponse;
import com.weather.chatbot.dto.response.ConversationResponse;
import com.weather.chatbot.mapper.ChatMapper;
import com.weather.chatbot.model.ChatConversation;
import com.weather.chatbot.model.ChatMessage;
import com.weather.chatbot.model.PendingSimulationAction;
import com.weather.chatbot.repository.ChatConversationRepository;
import com.weather.chatbot.repository.ChatMessageRepository;
import com.weather.chatbot.service.ChatService;
import com.weather.commons.exception.AppException;
import com.weather.security.jwt.JwtUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Triển khai {@link ChatService}: quản lý hội thoại và điều phối một lượt chat (agent, nếu không được thì luồng luật) và việc
 * xác nhận / hủy mô phỏng. Mọi số liệu lấy trực tiếp từ service1 / service2 / simulation-service.
 */
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements ChatService {

    private final ChatConversationRepository conversationRepository;
    private final ChatMessageRepository messageRepository;
    private final ChatMapper mapper;
    private final ChatAgent chatAgent;
    private final RuleBasedResponder ruleBasedResponder;
    private final SimulationActionRunner simulationRunner;

    @Override
    public List<ConversationResponse> listConversations(String userId) {
        return conversationRepository.findByUserIdOrderByUpdatedAtDesc(userId).stream()
                .map(mapper::toConversationResponse)
                .toList();
    }

    @Override
    public ConversationResponse createConversation(String userId, CreateConversationRequest request) {
        Instant now = Instant.now();
        String title = (request != null && request.getTitle() != null && !request.getTitle().isBlank())
                ? request.getTitle().trim()
                : "Trò chuyện mới";
        ChatConversation saved = conversationRepository.save(ChatConversation.builder()
                .userId(userId)
                .title(title)
                .createdAt(now)
                .updatedAt(now)
                .build());
        return mapper.toConversationResponse(saved);
    }

    @Override
    public List<ChatMessageResponse> getMessages(String userId, String conversationId) {
        requireOwnedConversation(userId, conversationId);
        return messageRepository.findByConversationIdOrderByCreatedAtAsc(conversationId).stream()
                .map(mapper::toMessageResponse)
                .toList();
    }

    @Override
    public void deleteConversation(String userId, String conversationId) {
        ChatConversation conversation = requireOwnedConversation(userId, conversationId);
        messageRepository.deleteByConversationId(conversation.getId());
        conversationRepository.delete(conversation);
    }

    @Override
    public ChatReplyResponse sendMessage(JwtUserPrincipal user,
                                         String bearerToken,
                                         String conversationId,
                                         SendMessageRequest request) {
        ChatConversation conversation = requireOwnedConversation(user.userId(), conversationId);
        String rawMessage = request.getMessage().trim();
        String locale = (request.getLocale() == null || request.getLocale().isBlank()) ? "vi" : request.getLocale();

        ChatMessage userMessage = messageRepository.save(ChatMessage.builder()
                .conversationId(conversationId)
                .role(ChatRoles.USER)
                .content(rawMessage)
                .createdAt(Instant.now())
                .build());

        RuleBasedResponder.Outcome outcome = answer(user, bearerToken, conversation, userMessage, rawMessage, locale);
        // Thời lượng / đơn vị vừa bị từ chối, hoặc kịch bản đã được đề xuất xong, thì không nhớ cho lượt sau
        // (chỉ kế thừa thông số khi chatbot vừa hỏi lại thông số còn thiếu).
        if (outcome.metadata().containsKey(RuleBasedResponder.REJECTED_HOURS)
                || outcome.metadata().containsKey(RuleBasedResponder.REJECTED_UNIT) || outcome.pendingAction() != null) {
            conversation.setLastHours(null);
            conversation.setLastAdjustments(null);
            conversation.setLastSustained(null);
        }

        ChatMessage assistantMessage = messageRepository.save(ChatMessage.builder()
                .conversationId(conversationId)
                .role(ChatRoles.ASSISTANT)
                .content(outcome.content())
                .intent(outcome.intent())
                .metadata(outcome.metadata())
                .pendingAction(outcome.pendingAction())
                .createdAt(Instant.now())
                .build());

        if ("Trò chuyện mới".equals(conversation.getTitle()) || "New conversation".equals(conversation.getTitle())) {
            conversation.setTitle(rawMessage.length() > 60 ? rawMessage.substring(0, 60) + "..." : rawMessage);
        }
        conversation.setUpdatedAt(Instant.now());
        conversation = conversationRepository.save(conversation);

        return ChatReplyResponse.builder()
                .conversation(mapper.toConversationResponse(conversation))
                .userMessage(mapper.toMessageResponse(userMessage))
                .assistantMessage(mapper.toMessageResponse(assistantMessage))
                .build();
    }

    /** Agent trả lời trước; không dùng được (chưa có khóa, hết hạn mức, lỗi, số liệu sai) thì lùi về luồng luật. */
    private RuleBasedResponder.Outcome answer(JwtUserPrincipal user, String bearerToken, ChatConversation conversation,
                                              ChatMessage userMessage, String rawMessage, String locale) {
        List<ChatMessage> history = messageRepository.findByConversationIdOrderByCreatedAtAsc(conversation.getId()).stream()
                .filter(m -> !m.getId().equals(userMessage.getId())).toList();
        Optional<ChatAgent.Result> agent = chatAgent.run(user, bearerToken, history, rawMessage, locale);
        if (agent.isEmpty()) {
            return ruleBasedResponder.respond(user, bearerToken, conversation, history, rawMessage, locale);
        }
        ChatAgent.Result result = agent.get();
        if (!IntentTypes.GENERAL_HELP.equals(result.intent())) {
            conversation.setLastIntent(result.intent());
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("understoodBy", "AGENT");
        metadata.put("writtenBy", "LLM");
        metadata.put("tools", result.tools());
        return new RuleBasedResponder.Outcome(result.content(), metadata, result.action(), result.intent());
    }

    @Override
    public ChatMessageResponse confirmAction(JwtUserPrincipal user,
                                             String bearerToken,
                                             String conversationId,
                                             String messageId) {
        ChatConversation conversation = requireOwnedConversation(user.userId(), conversationId);
        ChatMessage message = messageRepository.findByIdAndConversationId(messageId, conversationId)
                .orElseThrow(() -> AppException.notFound(MessageKeys.MESSAGE_NOT_FOUND));

        PendingSimulationAction action = message.getPendingAction();
        if (action == null || !ChatRoles.ACTION_PENDING.equals(action.getStatus())) {
            throw AppException.badRequest(MessageKeys.ACTION_NOT_PENDING);
        }
        if (!SimulationProposer.canRun(user)) {
            throw AppException.unauthorized(MessageKeys.ACTION_FORBIDDEN);
        }

        simulationRunner.run(action, message, bearerToken);

        message.setPendingAction(action);
        ChatMessage saved = messageRepository.save(message);
        // Kết quả vừa được trả trong hội thoại: câu hỏi tiếp theo hiểu là hỏi về kết quả này.
        if (ChatRoles.ACTION_CONFIRMED.equals(action.getStatus())) {
            conversation.setLastIntent(IntentTypes.SIMULATION_EXPLAIN);
        }
        conversation.setUpdatedAt(Instant.now());
        conversationRepository.save(conversation);
        return mapper.toMessageResponse(saved);
    }

    @Override
    public ChatMessageResponse cancelAction(JwtUserPrincipal user,
                                            String bearerToken,
                                            String conversationId,
                                            String messageId) {
        ChatConversation conversation = requireOwnedConversation(user.userId(), conversationId);
        ChatMessage message = messageRepository.findByIdAndConversationId(messageId, conversationId)
                .orElseThrow(() -> AppException.notFound(MessageKeys.MESSAGE_NOT_FOUND));

        PendingSimulationAction action = message.getPendingAction();
        if (action == null || !ChatRoles.ACTION_PENDING.equals(action.getStatus())) {
            throw AppException.badRequest(MessageKeys.ACTION_NOT_PENDING);
        }

        action.setStatus(ChatRoles.ACTION_CANCELLED);
        action.setResolvedAt(Instant.now());
        message.setPendingAction(action);
        message.setContent("Đã hủy yêu cầu chạy mô phỏng \"" + action.getScenarioName() + "\".");

        ChatMessage saved = messageRepository.save(message);
        conversation.setUpdatedAt(Instant.now());
        conversationRepository.save(conversation);
        return mapper.toMessageResponse(saved);
    }

    private ChatConversation requireOwnedConversation(String userId, String conversationId) {
        return conversationRepository.findByIdAndUserId(conversationId, userId)
                .orElseThrow(() -> AppException.notFound(MessageKeys.CONVERSATION_NOT_FOUND));
    }

}
