package com.weather.service1.service.impl;

import com.weather.service1.client.FcmClient;
import com.weather.service1.component.NotificationTexts;
import com.weather.service1.config.AppProperties;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.NotificationEvent;
import com.weather.service1.model.NotificationSettings;
import com.weather.service1.model.NotificationType;
import com.weather.service1.model.PushMessage;
import com.weather.service1.model.UserDevice;
import com.weather.service1.model.UserNotification;
import com.weather.service1.model.UserPreference;
import com.weather.service1.repository.UserDeviceRepository;
import com.weather.service1.repository.UserPreferenceRepository;
import com.weather.service1.service.NotificationSettingsService;
import com.weather.service1.service.PushNotificationService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
public class PushNotificationServiceImpl implements PushNotificationService {

    private final FcmClient fcm;
    private final UserDeviceRepository deviceRepository;
    private final UserPreferenceRepository preferenceRepository;
    private final NotificationSettingsService settingsService;
    private final NotificationTexts texts;
    private final TaskExecutor executor;
    private final AppProperties props;

    public PushNotificationServiceImpl(FcmClient fcm, UserDeviceRepository deviceRepository,
                                       UserPreferenceRepository preferenceRepository,
                                       NotificationSettingsService settingsService, NotificationTexts texts,
                                       @Qualifier("pushTaskExecutor") TaskExecutor executor, AppProperties props) {
        this.fcm = fcm;
        this.deviceRepository = deviceRepository;
        this.preferenceRepository = preferenceRepository;
        this.settingsService = settingsService;
        this.texts = texts;
        this.executor = executor;
        this.props = props;
    }

    @Override
    public void pushCreated(Collection<UserNotification> created, Map<String, NotificationEvent> events) {
        if (created == null || created.isEmpty() || !fcm.available()) {
            return;
        }
        Map<String, List<NotificationEvent>> byUser = new LinkedHashMap<>();
        for (UserNotification n : created) {
            NotificationEvent e = events.get(n.getEventId());
            if (e != null) {
                byUser.computeIfAbsent(n.getUserId(), k -> new ArrayList<>()).add(e);
            }
        }
        submit(() -> {
            List<UserDevice> devices = deviceRepository.findByUserIds(byUser.keySet());
            List<PushMessage> messages = new ArrayList<>();
            for (UserDevice d : devices) {
                for (NotificationEvent e : byUser.getOrDefault(d.getUserId(), List.of())) {
                    messages.add(message(d, e));
                }
            }
            send(messages);
        });
    }

    @Override
    public void pushBroadcast(NotificationEvent event) {
        if (event == null || !fcm.available()) {
            return;
        }
        submit(() -> {
            List<UserDevice> devices = deviceRepository.findAll();
            Set<String> userIds = new HashSet<>();
            devices.forEach(d -> userIds.add(d.getUserId()));
            Map<String, UserPreference> prefs = new HashMap<>();
            userIds.forEach(uid -> prefs.put(uid, null));
            preferenceRepository.findAllById(userIds).forEach(p -> prefs.put(p.getId(), p));
            Map<String, NotificationSettings> settings = settingsService.effective(prefs);
            LocalTime local = LocalTime.ofInstant(Instant.now(), ZoneId.of(props.getWeather().getTimezone()));
            List<PushMessage> messages = new ArrayList<>();
            for (UserDevice d : devices) {
                NotificationSettings s = settings.get(d.getUserId());
                if (s != null && s.allows(NotificationType.SYSTEM) && !s.quietFor(event.getSeverity(), local)) {
                    messages.add(message(d, event));
                }
            }
            send(messages);
        });
    }

    private void submit(Runnable task) {
        try {
            executor.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    log.warn("Gửi thông báo đẩy lỗi: {}", e.toString());
                }
            });
        } catch (TaskRejectedException e) {
            log.warn("Hàng đợi thông báo đẩy đầy, bỏ qua lượt này");
        }
    }

    private void send(List<PushMessage> messages) {
        if (messages.isEmpty()) {
            return;
        }
        int sent = 0;
        Set<String> invalid = new HashSet<>();
        for (PushMessage m : messages) {
            if (invalid.contains(m.token())) {
                continue;
            }
            FcmClient.Result result = fcm.send(m);
            if (result == FcmClient.Result.SENT) {
                sent++;
            } else if (result == FcmClient.Result.INVALID_TOKEN) {
                invalid.add(m.token());
            }
        }
        long removed = deviceRepository.deleteTokens(invalid);
        log.info("Thông báo đẩy: gửi {}/{} , xóa {} thiết bị có token không còn hợp lệ", sent, messages.size(), removed);
    }

    /** Nội dung theo ngôn ngữ của thiết bị (sự kiện có messageKey) hoặc nguyên văn (thông báo hệ thống). */
    private PushMessage message(UserDevice device, NotificationEvent e) {
        Locale locale = device.getLocale() == null || device.getLocale().isBlank() ? null
                : Locale.forLanguageTag(device.getLocale());
        boolean translated = e.getMessageKey() != null && !e.getMessageKey().isBlank();
        String title = translated ? texts.title(e.getMessageKey(), e.getParams(), locale) : e.getTitle();
        String body = translated ? texts.content(e.getMessageKey(), e.getParams(), locale) : e.getContent();
        Map<String, String> data = new LinkedHashMap<>();
        data.put("eventId", e.getId());
        put(data, "type", e.getType() == null ? null : e.getType().name());
        put(data, "severity", e.getSeverity() == null ? null : e.getSeverity().name());
        put(data, "link", e.getLink());
        put(data, "regionCode", e.getRegionCode());
        boolean high = e.getSeverity() == AdvisoryLevel.WARNING || e.getSeverity() == AdvisoryLevel.DANGER;
        return new PushMessage(device.getToken(), title, body, data, high);
    }

    private static void put(Map<String, String> data, String key, String value) {
        if (value != null) {
            data.put(key, value);
        }
    }
}
