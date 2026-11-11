package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.Roles;
import com.weather.service1.dto.request.BroadcastRequest;
import com.weather.service1.dto.response.BroadcastListResponse;
import com.weather.service1.dto.response.BroadcastResponse;
import com.weather.service1.mapper.NotificationMapper;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.NotificationAudience;
import com.weather.service1.model.NotificationEvent;
import com.weather.service1.model.NotificationType;
import com.weather.service1.repository.NotificationEventRepository;
import com.weather.service1.service.NotificationBroadcastService;
import com.weather.service1.service.PushNotificationService;
import com.weather.service1.util.CurrentUserUtils;
import com.weather.service1.util.PagingUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Thông báo hệ thống của quản trị viên: một sự kiện SYSTEM / audience ALL (insert, dedupeKey "SYSTEM:&lt;uuid&gt;", nội dung nguyên
 * văn, không messageKey); người dùng nhận lười khi lấy danh sách / đếm (NotificationServiceImpl), thiết bị đã đăng ký nhận thông
 * báo đẩy ngay (PushNotificationService#pushBroadcast).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationBroadcastServiceImpl implements NotificationBroadcastService {

    private static final String DEDUPE_PREFIX = "SYSTEM:";
    /** Đường dẫn trong FE: bắt đầu bằng "/" (không phải "//"), không khoảng trắng. */
    private static final Pattern FE_PATH = Pattern.compile("/(?!/)\\S*");

    private final NotificationEventRepository eventRepository;
    private final NotificationMapper notificationMapper;
    private final PushNotificationService pushService;
    private final AppProperties props;

    @Override
    public BroadcastResponse send(String userId, Collection<String> roles, BroadcastRequest request) {
        String uid = CurrentUserUtils.requireRole(userId, roles, Roles.ADMIN);
        AppProperties.BroadcastProps b = props.getNotification().getBroadcast();
        String title = request.title().trim();
        String content = request.content().trim();
        if (title.length() > b.getTitleMaxLength()) {
            throw AppException.badRequest("notification.broadcast.title.tooLong", b.getTitleMaxLength());
        }
        if (content.length() > b.getContentMaxLength()) {
            throw AppException.badRequest("notification.broadcast.content.tooLong", b.getContentMaxLength());
        }
        String link = request.link() == null || request.link().isBlank() ? null : request.link().trim();
        if (link != null && (link.length() > b.getLinkMaxLength() || !FE_PATH.matcher(link).matches())) {
            throw AppException.badRequest("notification.broadcast.link.invalid", b.getLinkMaxLength());
        }
        int hours = request.expiresInHours() == null ? b.getDefaultExpiresInHours() : request.expiresInHours();
        if (hours < 1 || hours > b.getMaxExpiresInHours()) {
            throw AppException.badRequest("notification.broadcast.expiresInHours.invalid", b.getMaxExpiresInHours());
        }
        // Cùng độ chính xác với bản lưu trong MongoDB (ms) để createdAt trả về khớp với danh sách.
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        NotificationEvent saved = eventRepository.insert(NotificationEvent.builder()
                .type(NotificationType.SYSTEM)
                .severity(AdvisoryLevel.valueOf(request.severity()))
                .title(title)
                .content(content)
                .audience(NotificationAudience.ALL)
                .link(link)
                .dedupeKey(DEDUPE_PREFIX + UUID.randomUUID())
                .createdBy(uid)
                .createdAt(now)
                .expiresAt(now.plus(Duration.ofHours(hours)))
                .build());
        log.info("Quản trị viên {} gửi thông báo hệ thống {} ({}, hết hạn sau {} giờ)", uid, saved.getId(), saved.getSeverity(), hours);
        pushService.pushBroadcast(saved);
        return notificationMapper.toBroadcast(saved);
    }

    @Override
    public BroadcastListResponse list(String userId, Collection<String> roles, Integer page, Integer size) {
        CurrentUserUtils.requireRole(userId, roles, Roles.ADMIN);
        int p = PagingUtils.page(page);
        int s = PagingUtils.size(size, props.getNotification().getDefaultPageSize(), props.getNotification().getMaxPageSize());
        Page<NotificationEvent> result = eventRepository.findByTypeAndAudience(NotificationType.SYSTEM, NotificationAudience.ALL,
                PageRequest.of(p, s, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("_id"))));
        return notificationMapper.toBroadcastList(result.getContent().stream().map(notificationMapper::toBroadcastItem).toList(),
                p, s, result.getTotalElements());
    }
}
