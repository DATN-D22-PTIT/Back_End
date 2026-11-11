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
 * Thiết bị nhận thông báo đẩy (collection user_devices): mỗi FCM registration token một bản ghi (unique). App gọi đăng ký mỗi
 * lần mở / đăng nhập (cập nhật lastSeenAt); token đăng ký bởi người khác thì chuyển sang người mới (máy dùng chung). locale:
 * ngôn ngữ của nội dung đẩy. Index (config/MongoIndexInitializer): ux_devices_token, ix_devices_user, ttl_devices_last_seen.
 */
@Document(collection = MongoCollections.USER_DEVICES)
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserDevice {

    @Id
    private String id;

    private String token;

    private String userId;

    private DevicePlatform platform;

    private String locale;

    private String appVersion;

    private Instant createdAt;

    private Instant lastSeenAt;
}
