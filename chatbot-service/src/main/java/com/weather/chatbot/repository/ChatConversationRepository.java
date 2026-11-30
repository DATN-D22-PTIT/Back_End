package com.weather.chatbot.repository;

import com.weather.chatbot.model.ChatConversation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

/**
 * Repository truy vấn hội thoại chatbot theo người dùng.
 */
public interface ChatConversationRepository extends MongoRepository<ChatConversation, String> {

    List<ChatConversation> findByUserIdOrderByUpdatedAtDesc(String userId);

    Optional<ChatConversation> findByIdAndUserId(String id, String userId);
}
