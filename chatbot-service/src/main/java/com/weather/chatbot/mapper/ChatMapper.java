package com.weather.chatbot.mapper;

import com.weather.chatbot.dto.response.ChatMessageResponse;
import com.weather.chatbot.dto.response.ConversationResponse;
import com.weather.chatbot.dto.response.PendingActionResponse;
import com.weather.chatbot.model.ChatConversation;
import com.weather.chatbot.model.ChatMessage;
import com.weather.chatbot.model.PendingSimulationAction;
import org.springframework.stereotype.Component;

/**
 * Chuyển đổi model chatbot sang DTO phản hồi.
 */
@Component
public class ChatMapper {

    /**
     * Chuyển {@link ChatConversation} sang {@link ConversationResponse}.
     */
    public ConversationResponse toConversationResponse(ChatConversation model) {
        if (model == null) {
            return null;
        }
        return ConversationResponse.builder()
                .id(model.getId())
                .title(model.getTitle())
                .lastIntent(model.getLastIntent())
                .createdAt(model.getCreatedAt())
                .updatedAt(model.getUpdatedAt())
                .build();
    }

    /**
     * Chuyển {@link ChatMessage} sang {@link ChatMessageResponse}.
     */
    public ChatMessageResponse toMessageResponse(ChatMessage model) {
        if (model == null) {
            return null;
        }
        return ChatMessageResponse.builder()
                .id(model.getId())
                .conversationId(model.getConversationId())
                .role(model.getRole())
                .content(model.getContent())
                .intent(model.getIntent())
                .metadata(model.getMetadata())
                .pendingAction(toPendingActionResponse(model.getPendingAction()))
                .createdAt(model.getCreatedAt())
                .build();
    }

    /**
     * Chuyển {@link PendingSimulationAction} sang {@link PendingActionResponse}.
     */
    public PendingActionResponse toPendingActionResponse(PendingSimulationAction action) {
        if (action == null) {
            return null;
        }
        return PendingActionResponse.builder()
                .actionType(action.getActionType())
                .status(action.getStatus())
                .scenarioName(action.getScenarioName())
                .targetType(action.getTargetType())
                .regionCode(action.getRegionCode())
                .regionName(action.getRegionName())
                .horizonHours(action.getHorizonHours())
                .mode(action.getMode())
                .modifications(action.getModifications())
                .scenarioId(action.getScenarioId())
                .sessionId(action.getSessionId())
                .errorMessage(action.getErrorMessage())
                .resolvedAt(action.getResolvedAt())
                .build();
    }
}
