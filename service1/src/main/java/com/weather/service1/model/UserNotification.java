package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;
import org.springframework.data.mongodb.core.mapping.FieldType;

import java.time.Instant;

/**
 * Thông báo của một người dùng (collection user_notifications): mỗi (userId, eventId) một bản ghi (unique). type và
 * eventCreatedAt chép từ sự kiện để lọc / sắp danh sách không cần join; expiresAt chép từ sự kiện (TTL dọn cùng sự kiện).
 * deleted = người dùng đã xóa khỏi danh sách (giữ bản ghi để job không tạo lại).
 * <p>Index (config/MongoIndexInitializer): ux_user_notification (unique userId + eventId), ix_unread,
 * ix_user_notifications_list, ttl_user_notifications_expires.
 */
@Document(collection = MongoCollections.USER_NOTIFICATIONS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserNotification {

    /** ObjectId do MongoDB sinh khi upsert. */
    @Id
    private String id;

    private String userId;

    /** _id (ObjectId) của notification_events. */
    @Field(targetType = FieldType.OBJECT_ID)
    private String eventId;

    private NotificationChannel channel;

    private NotificationType type;

    @Field("isRead")
    private boolean read;

    private boolean deleted;

    private Instant deliveredAt;

    private Instant readAt;

    private Instant eventCreatedAt;

    private Instant expiresAt;
}
