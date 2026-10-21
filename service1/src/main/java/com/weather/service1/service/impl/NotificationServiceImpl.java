package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.component.NotificationTexts;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.dto.response.NotificationItemResponse;
import com.weather.service1.dto.response.NotificationListResponse;
import com.weather.service1.dto.response.ReadAllResponse;
import com.weather.service1.dto.response.UnreadCountResponse;
import com.weather.service1.mapper.NotificationMapper;
import com.weather.service1.model.NotificationAudience;
import com.weather.service1.model.NotificationEvent;
import com.weather.service1.model.NotificationSettings;
import com.weather.service1.model.NotificationType;
import com.weather.service1.model.UserNotification;
import com.weather.service1.repository.NotificationEventRepository;
import com.weather.service1.repository.UserNotificationRepository;
import com.weather.service1.service.NotificationService;
import com.weather.service1.service.NotificationSettingsService;
import com.weather.service1.util.CurrentUserUtils;
import com.weather.service1.util.PagingUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Thông báo của người dùng: đọc user_notifications (lọc / sắp / phân trang theo type, eventCreatedAt chép sẵn) rồi nạp sự kiện
 * một lượt theo _id để dịch tiêu đề / nội dung. Thông báo hệ thống (audience ALL) được tạo lười trước khi lấy danh sách / đếm.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    private static final String STATUS_ALL = "all";
    private static final String STATUS_UNREAD = "unread";

    private final UserNotificationRepository userNotificationRepository;
    private final NotificationEventRepository eventRepository;
    private final NotificationSettingsService settingsService;
    private final NotificationMapper notificationMapper;
    private final NotificationTexts texts;
    private final UnitCatalog catalog;
    private final AppProperties props;

    @Override
    public NotificationListResponse list(String userId, String status, String type, Integer page, Integer size) {
        String uid = CurrentUserUtils.requireUser(userId);
        boolean unreadOnly = unreadOnly(status);
        NotificationType t = type(type);
        int p = PagingUtils.page(page);
        int s = PagingUtils.size(size, props.getNotification().getDefaultPageSize(), props.getNotification().getMaxPageSize());
        syncBroadcasts(uid);
        List<UserNotification> rows = userNotificationRepository.findPage(uid, unreadOnly, t, (long) p * s, s);
        long total = userNotificationRepository.count(uid, unreadOnly, t);
        long unread = unreadOnly && t == null ? total : userNotificationRepository.count(uid, true, null);
        Map<String, NotificationEvent> events = new HashMap<>();
        eventRepository.findAllById(rows.stream().map(UserNotification::getEventId).distinct().toList())
                .forEach(e -> events.put(e.getId(), e));
        // Sự kiện vừa bị TTL xóa (user_notifications cùng hạn sẽ bị xóa ngay sau đó) thì bỏ qua.
        List<NotificationItemResponse> items = rows.stream().filter(r -> events.containsKey(r.getEventId()))
                .map(r -> item(events.get(r.getEventId()), r)).toList();
        return notificationMapper.toList(items, unread, p, s, total);
    }

    @Override
    public UnreadCountResponse unreadCount(String userId) {
        String uid = CurrentUserUtils.requireUser(userId);
        syncBroadcasts(uid);
        return new UnreadCountResponse(userNotificationRepository.count(uid, true, null));
    }

    @Override
    public NotificationItemResponse markRead(String userId, String id) {
        String uid = CurrentUserUtils.requireUser(userId);
        String eventId = id == null ? "" : id.trim();
        UserNotification n = userNotificationRepository.markRead(uid, eventId, Instant.now())
                .orElseThrow(() -> AppException.notFound("notification.notFound", eventId));
        NotificationEvent event = eventRepository.findById(eventId)
                .orElseThrow(() -> AppException.notFound("notification.notFound", eventId));
        return item(event, n);
    }

    @Override
    public ReadAllResponse markAllRead(String userId) {
        return new ReadAllResponse(userNotificationRepository.markAllRead(CurrentUserUtils.requireUser(userId), Instant.now()));
    }

    @Override
    public void delete(String userId, String id) {
        String uid = CurrentUserUtils.requireUser(userId);
        String eventId = id == null ? "" : id.trim();
        if (!userNotificationRepository.softDelete(uid, eventId)) {
            throw AppException.notFound("notification.notFound", eventId);
        }
    }

    /**
     * Tạo user_notifications còn thiếu cho thông báo hệ thống còn hạn mà người dùng được nhận (bật tổng + SYSTEM; tạo sau lần đầu
     * lưu cài đặt hoặc trong system-lookback; giờ yên lặng chỉ nhận DANGER). Lỗi chỉ ghi log: danh sách / đếm vẫn trả.
     */
    private void syncBroadcasts(String uid) {
        try {
            NotificationSettings settings = settingsService.effective(uid);
            if (!settings.allows(NotificationType.SYSTEM)) {
                return;
            }
            Instant now = Instant.now();
            Instant lookback = now.minus(props.getNotification().getSystemLookback());
            Instant since = settings.since() != null && settings.since().isBefore(lookback) ? settings.since() : lookback;
            LocalTime local = LocalTime.ofInstant(now, ZoneId.of(props.getWeather().getTimezone()));
            List<NotificationEvent> events = eventRepository.findActiveSince(NotificationType.SYSTEM, NotificationAudience.ALL,
                    since, now).stream().filter(e -> !settings.quietFor(e.getSeverity(), local)).toList();
            if (events.isEmpty()) {
                return;
            }
            Set<String> existing = userNotificationRepository.findExistingEventIds(uid,
                    events.stream().map(NotificationEvent::getId).toList());
            List<UserNotification> missing = events.stream().filter(e -> !existing.contains(e.getId()))
                    .map(e -> notificationMapper.toUserNotification(uid, e, now)).toList();
            if (!missing.isEmpty()) {
                userNotificationRepository.upsertAll(missing);
            }
        } catch (RuntimeException e) {
            log.warn("Không tạo được thông báo hệ thống cho người dùng {}: {}", uid, e.toString());
        }
    }

    private NotificationItemResponse item(NotificationEvent e, UserNotification n) {
        boolean translated = e.getMessageKey() != null && !e.getMessageKey().isBlank();
        String title = translated ? texts.title(e.getMessageKey(), e.getParams()) : e.getTitle();
        String content = translated ? texts.content(e.getMessageKey(), e.getParams()) : e.getContent();
        String regionName = e.getRegionCode() == null ? null
                : catalog.province(e.getRegionCode()).map(UnitCatalog.ProvinceInfo::name).orElse(null);
        return notificationMapper.toItem(e, n, title, content, regionName);
    }

    private static boolean unreadOnly(String status) {
        String s = status == null ? "" : status.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty() || s.equals(STATUS_ALL)) {
            return false;
        }
        if (s.equals(STATUS_UNREAD)) {
            return true;
        }
        throw AppException.badRequest("notification.status.invalid");
    }

    private static NotificationType type(String type) {
        String t = type == null ? "" : type.trim();
        if (t.isEmpty()) {
            return null;
        }
        return NotificationType.USER_TYPES.stream().filter(u -> u.name().equalsIgnoreCase(t)).findFirst()
                .orElseThrow(() -> AppException.badRequest("notification.type.invalid", t));
    }
}
