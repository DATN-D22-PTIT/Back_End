package com.weather.service1.mapper;

import com.weather.service1.dto.request.NotificationSettingsRequest;
import com.weather.service1.dto.response.BroadcastListResponse;
import com.weather.service1.dto.response.BroadcastResponse;
import com.weather.service1.dto.response.NotificationItemResponse;
import com.weather.service1.dto.response.NotificationListResponse;
import com.weather.service1.dto.response.NotificationSettingsResponse;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.NotificationChannel;
import com.weather.service1.model.NotificationEvent;
import com.weather.service1.model.NotificationPreference;
import com.weather.service1.model.NotificationScope;
import com.weather.service1.model.NotificationSettings;
import com.weather.service1.model.NotificationType;
import com.weather.service1.model.QuietHours;
import com.weather.service1.model.UserNotification;
import com.weather.service1.util.TimeUtils;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Chuyển đổi thông báo: sự kiện + thông báo của người dùng (tiêu đề / nội dung đã dịch, tên tỉnh do service nạp trước) -> DTO;
 * cài đặt hiệu lực -> DTO; request cài đặt -> phần chung lưu ở user_preferences.notifications; sự kiện -> user_notifications.
 * Thời gian trả về theo ISO-8601 giờ Việt Nam.
 */
@Component
public class NotificationMapper {

    public NotificationItemResponse toItem(NotificationEvent event, UserNotification notification, String title, String content,
                                           String regionName) {
        return new NotificationItemResponse(event.getId(), event.getType(), event.getSeverity(), title, content,
                event.getRegionCode(), regionName, event.getLink(), TimeUtils.iso(event.getCreatedAt()), notification.isRead());
    }

    public NotificationListResponse toList(List<NotificationItemResponse> items, long unreadCount, int page, int size, long total) {
        return new NotificationListResponse(items, unreadCount, page, size, total);
    }

    /** Cài đặt hiệu lực; types theo thứ tự {@link NotificationType#USER_TYPES}. */
    public NotificationSettingsResponse toSettings(NotificationSettings s) {
        Map<NotificationType, Boolean> types = new LinkedHashMap<>();
        NotificationType.USER_TYPES.forEach(t -> types.put(t, Boolean.TRUE.equals(s.types().get(t))));
        QuietHours q = s.quietHours();
        return new NotificationSettingsResponse(s.enabled(), types, s.scope(), s.minLevel(),
                new NotificationSettingsResponse.QuietHours(Boolean.TRUE.equals(q.enabled()), q.start(), q.end()),
                s.defaultRegionCode());
    }

    /** Phần chung của request (đã kiểm tra) -> sub-document; {@code createdAt} = lần lưu đầu tiên (giữ nguyên khi lưu lại). */
    public NotificationPreference toPreference(NotificationSettingsRequest r, Instant createdAt, Instant updatedAt) {
        NotificationSettingsRequest.QuietHours q = r.quietHours();
        return NotificationPreference.builder()
                .enabled(r.enabled())
                .scope(NotificationScope.valueOf(r.scope()))
                .minLevel(AdvisoryLevel.valueOf(r.minLevel()))
                .quietHours(new QuietHours(q.enabled(), q.start(), q.end()))
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .build();
    }

    /** Thông báo chưa đọc của {@code userId} cho sự kiện đã ghi (cần _id, type, createdAt, expiresAt). */
    public UserNotification toUserNotification(String userId, NotificationEvent event, Instant deliveredAt) {
        return UserNotification.builder()
                .userId(userId)
                .eventId(event.getId())
                .channel(NotificationChannel.IN_APP)
                .type(event.getType())
                .read(false)
                .deleted(false)
                .deliveredAt(deliveredAt)
                .eventCreatedAt(event.getCreatedAt())
                .expiresAt(event.getExpiresAt())
                .build();
    }

    public BroadcastResponse toBroadcast(NotificationEvent event) {
        return new BroadcastResponse(event.getId(), TimeUtils.iso(event.getCreatedAt()));
    }

    public BroadcastListResponse.Item toBroadcastItem(NotificationEvent e) {
        return new BroadcastListResponse.Item(e.getId(), e.getTitle(), e.getContent(), e.getSeverity(), e.getLink(),
                TimeUtils.iso(e.getCreatedAt()), TimeUtils.iso(e.getExpiresAt()), e.getCreatedBy());
    }

    public BroadcastListResponse toBroadcastList(List<BroadcastListResponse.Item> items, int page, int size, long total) {
        return new BroadcastListResponse(items, page, size, total);
    }
}
