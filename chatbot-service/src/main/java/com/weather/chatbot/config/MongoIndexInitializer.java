package com.weather.chatbot.config;

import com.weather.chatbot.model.ChatConversation;
import com.weather.chatbot.model.ChatMessage;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Đảm bảo index cho chat_conversations và chat_messages khi service khởi động, gồm TTL theo app.chat.retention:
 * tin nhắn xóa sau thời hạn kể từ lúc gửi, hội thoại xóa sau thời hạn kể từ tin nhắn cuối.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MongoIndexInitializer {

    static final String TTL_CONVERSATIONS = "ttl_chat_conv_updated";
    static final String TTL_MESSAGES = "ttl_chat_msg_created";

    private final MongoTemplate mongoTemplate;
    private final AppProperties props;

    @PostConstruct
    public void ensureIndexes() {
        try {
            mongoTemplate.indexOps(ChatConversation.class).ensureIndex(
                    new Index().on("userId", Sort.Direction.ASC).on("updatedAt", Sort.Direction.DESC)
                            .named("ix_chat_conv_user_updated"));
            mongoTemplate.indexOps(ChatMessage.class).ensureIndex(
                    new Index().on("conversationId", Sort.Direction.ASC).on("createdAt", Sort.Direction.ASC)
                            .named("ix_chat_msg_conv_created"));
            Duration retention = props.getChat().getRetention();
            ensureTtl(ChatConversation.class, "updatedAt", TTL_CONVERSATIONS, retention);
            ensureTtl(ChatMessage.class, "createdAt", TTL_MESSAGES, retention);
        } catch (Exception e) {
            log.warn("Không thể tạo index chat lúc khởi động: {}", e.getMessage());
        }
    }

    /** Tạo TTL index; đã có thì cập nhật thời hạn theo cấu hình hiện tại. */
    private void ensureTtl(Class<?> type, String field, String name, Duration retention) {
        String collection = mongoTemplate.getCollectionName(type);
        boolean exists = mongoTemplate.indexOps(type).getIndexInfo().stream().anyMatch(i -> name.equals(i.getName()));
        if (exists) {
            mongoTemplate.getDb().runCommand(new Document("collMod", collection)
                    .append("index", new Document("name", name).append("expireAfterSeconds", retention.toSeconds())));
        } else {
            mongoTemplate.indexOps(type).ensureIndex(
                    new Index().on(field, Sort.Direction.ASC).named(name).expire(retention));
        }
    }
}
