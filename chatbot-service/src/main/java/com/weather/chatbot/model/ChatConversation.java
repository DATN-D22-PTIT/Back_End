package com.weather.chatbot.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.Map;

/**
 * Hội thoại của người dùng với trợ lý thời tiết AI.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "chat_conversations")
public class ChatConversation {

    @Id
    private String id;

    private String userId;

    private String title;

    private String lastIntent;

    // Ngữ cảnh cho câu hỏi tiếp theo ("còn ngày mai?"): mốc thời gian, địa điểm và thông số mô phỏng gần nhất.
    private String lastTimeScope;

    private String lastRegionCode;

    private String lastProvinceCode;

    private String lastRegionName;

    private Map<String, Double> lastAdjustments;

    private Integer lastHours;

    /** Kịch bản đang hỏi dở muốn duy trì thay đổi suốt thời gian mô phỏng (null = không). */
    private Boolean lastSustained;

    private Instant createdAt;

    private Instant updatedAt;
}
