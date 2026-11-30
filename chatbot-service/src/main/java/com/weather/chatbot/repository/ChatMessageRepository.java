package com.weather.chatbot.repository;

import com.weather.chatbot.model.ChatMessage;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

/**
 * Repository truy vấn tin nhắn theo hội thoại.
 */
public interface ChatMessageRepository extends MongoRepository<ChatMessage, String> {

    List<ChatMessage> findByConversationIdOrderByCreatedAtAsc(String conversationId);

    Optional<ChatMessage> findByIdAndConversationId(String id, String conversationId);

    void deleteByConversationId(String conversationId);
}
