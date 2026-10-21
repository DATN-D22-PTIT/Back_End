package com.weather.service1.service.impl;

import com.weather.commons.exception.AppException;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.dto.request.NotificationSettingsRequest;
import com.weather.service1.dto.response.NotificationSettingsResponse;
import com.weather.service1.mapper.NotificationMapper;
import com.weather.service1.model.NotificationChannel;
import com.weather.service1.model.NotificationPreference;
import com.weather.service1.model.NotificationSetting;
import com.weather.service1.model.NotificationSettings;
import com.weather.service1.model.NotificationType;
import com.weather.service1.model.QuietHours;
import com.weather.service1.model.UserPreference;
import com.weather.service1.repository.NotificationSettingRepository;
import com.weather.service1.repository.UserPreferenceRepository;
import com.weather.service1.service.NotificationSettingsService;
import com.weather.service1.util.CommuteWindowUtils;
import com.weather.service1.util.CurrentUserUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Cài đặt thông báo: phần chung ở user_preferences.notifications, vị trí mặc định ở user_preferences.defaultRegionCode (một lượt
 * $set notifications + defaultRegionCode + updatedAt), từng loại ở notification_settings (một lượt bulk upsert); trường chưa lưu
 * lấy mặc định app.notification.defaults.
 */
@Service
@RequiredArgsConstructor
public class NotificationSettingsServiceImpl implements NotificationSettingsService {

    private final UserPreferenceRepository preferenceRepository;
    private final NotificationSettingRepository settingRepository;
    private final NotificationMapper notificationMapper;
    private final UnitCatalog catalog;
    private final AppProperties props;

    @Override
    public NotificationSettingsResponse get(String userId) {
        return notificationMapper.toSettings(effective(CurrentUserUtils.requireUser(userId)));
    }

    @Override
    public NotificationSettingsResponse save(String userId, NotificationSettingsRequest request) {
        String uid = CurrentUserUtils.requireUser(userId);
        Map<NotificationType, Boolean> requested = parseTypes(request.types());
        NotificationSettingsRequest.QuietHours q = request.quietHours();
        if (Boolean.TRUE.equals(q.enabled()) && q.start().equals(q.end())) {
            throw AppException.badRequest("notification.settings.quietHours.invalid");
        }
        String defaultRegion = request.defaultRegionCode() == null || request.defaultRegionCode().isBlank() ? null
                : request.defaultRegionCode().trim();
        if (defaultRegion != null && catalog.province(defaultRegion).isEmpty()) {
            throw AppException.badRequest("notification.settings.defaultRegion.invalid", defaultRegion);
        }
        UserPreference current = preferenceRepository.findNotificationsById(uid).orElse(null);
        NotificationPreference general = current == null ? null : current.getNotifications();
        Map<NotificationType, Boolean> types = new EnumMap<>(merge(current, settingRepository.findGeneral(uid,
                NotificationChannel.IN_APP)).types());
        types.putAll(requested);
        Instant now = Instant.now();
        Instant createdAt = general != null && general.getCreatedAt() != null ? general.getCreatedAt() : now;
        preferenceRepository.setNotifications(uid, notificationMapper.toPreference(request, createdAt, now), defaultRegion, now);
        settingRepository.upsertGeneral(uid, NotificationChannel.IN_APP, types, now);
        return notificationMapper.toSettings(effective(uid));
    }

    @Override
    public NotificationSettings effective(String userId) {
        return merge(preferenceRepository.findNotificationsById(userId).orElse(null),
                settingRepository.findGeneral(userId, NotificationChannel.IN_APP));
    }

    @Override
    public Map<String, NotificationSettings> effective(Map<String, UserPreference> preferences) {
        Map<String, List<NotificationSetting>> rows = new HashMap<>();
        if (!preferences.isEmpty()) {
            settingRepository.findGeneralIn(preferences.keySet(), NotificationChannel.IN_APP)
                    .forEach(r -> rows.computeIfAbsent(r.getUserId(), k -> new ArrayList<>()).add(r));
        }
        Map<String, NotificationSettings> out = new HashMap<>();
        preferences.forEach((uid, pref) -> out.put(uid, merge(pref, rows.getOrDefault(uid, List.of()))));
        return out;
    }

    /**
     * Mặc định app.notification.defaults, ghi đè bằng phần chung đã lưu (trường không null) và các dòng từng loại; vị trí mặc
     * định = user_preferences.defaultRegionCode nếu là mã tỉnh hợp lệ.
     */
    private NotificationSettings merge(UserPreference preference, Collection<NotificationSetting> rows) {
        AppProperties.NotificationDefaults d = props.getNotification().getDefaults();
        Map<NotificationType, Boolean> types = new EnumMap<>(NotificationType.class);
        NotificationType.USER_TYPES.forEach(t -> types.put(t, Boolean.TRUE.equals(d.getTypes().get(t))));
        for (NotificationSetting r : rows) {
            if (r.getNotificationType() != null && NotificationType.USER_TYPES.contains(r.getNotificationType())) {
                types.put(r.getNotificationType(), r.isEnabled());
            }
        }
        String defaultRegion = preference == null || preference.getDefaultRegionCode() == null
                || catalog.province(preference.getDefaultRegionCode()).isEmpty() ? null : preference.getDefaultRegionCode();
        QuietHours quiet = new QuietHours(d.getQuietHours().isEnabled(), d.getQuietHours().getStart(), d.getQuietHours().getEnd());
        NotificationPreference pref = preference == null ? null : preference.getNotifications();
        if (pref == null) {
            return new NotificationSettings(d.isEnabled(), types, d.getScope(), d.getMinLevel(), quiet, null, defaultRegion);
        }
        QuietHours saved = pref.getQuietHours();
        if (saved != null && saved.enabled() != null && validTime(saved.start()) && validTime(saved.end())) {
            quiet = saved;
        }
        return new NotificationSettings(pref.getEnabled() != null ? pref.getEnabled() : d.isEnabled(), types,
                pref.getScope() != null ? pref.getScope() : d.getScope(),
                pref.getMinLevel() != null ? pref.getMinLevel() : d.getMinLevel(), quiet, pref.getCreatedAt(), defaultRegion);
    }

    /** types của request: khóa phải là một loại của {@link NotificationType#USER_TYPES}, giá trị khác null. */
    private static Map<NotificationType, Boolean> parseTypes(Map<String, Boolean> types) {
        Map<NotificationType, Boolean> out = new EnumMap<>(NotificationType.class);
        types.forEach((key, value) -> {
            NotificationType t = NotificationType.USER_TYPES.stream().filter(u -> u.name().equals(key)).findFirst()
                    .orElseThrow(() -> AppException.badRequest("notification.settings.type.invalid", key));
            if (value == null) {
                throw AppException.badRequest("notification.settings.type.invalid", key);
            }
            out.put(t, value);
        });
        return out;
    }

    private static boolean validTime(String hhmm) {
        try {
            CommuteWindowUtils.time(hhmm);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
