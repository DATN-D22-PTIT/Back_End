package com.weather.service1.model;

import com.weather.service1.constant.MongoCollections;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Bật / tắt một loại thông báo của người dùng (collection notification_settings): mỗi (userId, notificationType, channel IN_APP,
 * regionCode null) một dòng; service1 ghi đủ các loại của {@link NotificationType#USER_TYPES} khi người dùng lưu cài đặt. Loại
 * chưa có dòng dùng mặc định app.notification.defaults.types.
 * <p>Index (config/MongoIndexInitializer): ux_notify_setting (unique userId + notificationType + channel + regionCode).
 */
@Document(collection = MongoCollections.NOTIFICATION_SETTINGS)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationSetting {

    /** ObjectId do MongoDB sinh khi upsert. */
    @Id
    private String id;

    private String userId;

    private NotificationType notificationType;

    private NotificationChannel channel;

    private boolean enabled;

    /** Luôn null (cài đặt chung, không theo tỉnh). */
    private String regionCode;

    private Instant updatedAt;
}
