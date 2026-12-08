package com.weather.service1.service.impl;

import com.weather.service1.component.NotificationTexts;
import com.weather.service1.component.UnitCatalog;
import com.weather.service1.config.AppProperties;
import com.weather.service1.mapper.NotificationMapper;
import com.weather.service1.model.Advisory;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.CommuteOutlook;
import com.weather.service1.model.CommuteWindow;
import com.weather.service1.model.DailyOutlook;
import com.weather.service1.model.NotificationAudience;
import com.weather.service1.model.NotificationEvent;
import com.weather.service1.model.NotificationScope;
import com.weather.service1.model.NotificationSettings;
import com.weather.service1.model.NotificationType;
import com.weather.service1.model.UserLocationContext;
import com.weather.service1.model.UserNotification;
import com.weather.service1.model.UserPreference;
import com.weather.service1.repository.NotificationEventRepository;
import com.weather.service1.repository.UserLocationContextRepository;
import com.weather.service1.repository.UserNotificationRepository;
import com.weather.service1.repository.UserPreferenceRepository;
import com.weather.service1.service.AdvisoryService;
import com.weather.service1.service.NotificationDispatchService;
import com.weather.service1.service.NotificationSettingsService;
import com.weather.service1.service.PushNotificationService;
import com.weather.service1.util.CommuteWindowUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Sinh thông báo từ cảnh báo đã đánh giá ({@link AdvisoryService#activeAdvisories()}), mưa giờ đi làm
 * ({@link AdvisoryService#commuteOutlook}) và dự báo trong ngày ({@link AdvisoryService#dailyOutlook}). Mỗi lượt: nạp người nhận
 * (user_preferences + user_location_contexts + cài đặt), lập danh sách sự kiện theo dedupeKey cùng người nhận, ghi sự kiện một
 * lượt bulk ($setOnInsert, chỉ kéo dài expiresAt), rồi ghi user_notifications một lượt bulk (unique userId + eventId). Hai lượt
 * (sau job cảnh báo và sau job biển / bão / lũ) không chạy chồng nhau trong một instance.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationDispatchServiceImpl implements NotificationDispatchService {

    /** Khóa message của thông báo ({@code <khóa>.title} / {@code <khóa>.content}, xem component/NotificationTexts). */
    static final String KEY_ADVISORY = "notification.advisory";
    static final String KEY_RAIN = "notification.rain";
    static final String KEY_DAILY = "notification.daily";
    static final String KEY_DAILY_ADVISORY = "notification.daily.advisory";
    static final String KEY_DAILY_NO_ADVISORY = "notification.daily.noAdvisory";
    /** Tiền tố dedupeKey. */
    static final String PREFIX_ADVISORY = "ADVISORY:";
    static final String PREFIX_RAIN = "RAIN:";
    static final String PREFIX_DAILY = "DAILY:";
    /** Nhãn thời gian trong nội dung (giờ Việt Nam, không phụ thuộc ngôn ngữ). */
    private static final DateTimeFormatter TIME_LABEL = DateTimeFormatter.ofPattern("HH:mm dd/MM");
    private static final DateTimeFormatter DATE_LABEL = DateTimeFormatter.ofPattern("dd/MM");

    private final UserPreferenceRepository preferenceRepository;
    private final UserLocationContextRepository locationRepository;
    private final NotificationEventRepository eventRepository;
    private final UserNotificationRepository userNotificationRepository;
    private final NotificationSettingsService settingsService;
    private final PushNotificationService pushService;
    private final AdvisoryService advisoryService;
    private final UnitCatalog catalog;
    private final NotificationTexts texts;
    private final NotificationMapper notificationMapper;
    private final AppProperties props;

    private final ReentrantLock lock = new ReentrantLock();

    @Override
    public int dispatchAdvisories() {
        return run("cảnh báo / mưa giờ đi làm", () -> {
            Instant now = Instant.now();
            List<Recipient> recipients = recipients();
            Plan plan = new Plan();
            planAdvisories(recipients, now, plan);
            planRainAlerts(recipients, now, plan);
            dropLowerLevels(plan);
            return deliver(plan, now);
        });
    }

    @Override
    public int dispatchDailySummaries() {
        return run("bản tin sáng", () -> {
            Instant now = Instant.now();
            Plan plan = new Plan();
            planDailySummaries(recipients(), now, plan);
            return deliver(plan, now);
        });
    }

    /** Chạy một lượt (tuần tự trong instance), không ném lỗi; trả số thông báo mới. */
    private int run(String name, Supplier<Integer> task) {
        if (!props.getNotification().isDispatchEnabled()) {
            return 0;
        }
        lock.lock();
        try {
            int created = task.get();
            log.info("Sinh thông báo ({}): {} thông báo mới", name, created);
            return created;
        } catch (RuntimeException e) {
            log.warn("Sinh thông báo ({}) lỗi: {}", name, e.toString());
            return 0;
        } finally {
            lock.unlock();
        }
    }

    // ---------------------------------------------------------------- người nhận

    /**
     * Người dùng có user_preferences hoặc vị trí đã đăng nhập, kèm cài đặt hiệu lực; chỉ giữ người có vị trí mặc định hoặc địa
     * điểm yêu thích (mã tỉnh hợp lệ).
     */
    private List<Recipient> recipients() {
        Map<String, UserPreference> prefs = new HashMap<>();
        preferenceRepository.findNotificationTargets().forEach(p -> prefs.put(p.getId(), p));
        Map<String, UserLocationContext> latest = new HashMap<>();
        for (UserLocationContext c : locationRepository.findUserRegions()) {
            latest.merge(c.getUserId(), c, (a, b) -> updatedAt(b).isAfter(updatedAt(a)) ? b : a);
        }
        Set<String> userIds = new LinkedHashSet<>(prefs.keySet());
        userIds.addAll(latest.keySet());
        Map<String, UserPreference> byUser = new HashMap<>();
        userIds.forEach(uid -> byUser.put(uid, prefs.get(uid)));
        Map<String, NotificationSettings> settings = settingsService.effective(byUser);
        List<CommuteWindow> defaultWindows = advisoryService.defaultWindows();

        List<Recipient> out = new ArrayList<>();
        for (String uid : userIds) {
            UserPreference p = prefs.get(uid);
            UserLocationContext loc = latest.get(uid);
            List<String> favorites = p == null || p.getWatchedRegionCodes() == null ? List.of()
                    : p.getWatchedRegionCodes().stream().filter(this::isProvince).distinct().toList();
            NotificationSettings s = settings.get(uid);
            // Vị trí mặc định: đã chọn (defaultRegionCode) -> vị trí gần nhất (my-location) -> tỉnh yêu thích đầu tiên.
            String home = firstProvince(s.defaultRegionCode(), loc == null ? null : loc.getRegionCode(),
                    favorites.isEmpty() ? null : favorites.get(0));
            if (home == null) {
                continue;
            }
            Set<String> interest = new LinkedHashSet<>();
            if (s.scope() == NotificationScope.FAVORITES) {
                interest.addAll(favorites);
            }
            interest.add(home);
            List<CommuteWindow> windows = p != null && p.getCommuteWindows() != null && !p.getCommuteWindows().isEmpty()
                    && p.getCommuteWindows().stream().allMatch(CommuteWindowUtils::isValid) ? p.getCommuteWindows() : defaultWindows;
            out.add(new Recipient(uid, s, home, interest, windows));
        }
        return out;
    }

    // ---------------------------------------------------------------- lập danh sách sự kiện

    /** Cảnh báo ở vùng quan tâm: loại bật, level &ge; minLevel, bắt đầu trong advisory-lead, không bị giờ yên lặng chặn. */
    private void planAdvisories(List<Recipient> recipients, Instant now, Plan plan) {
        Map<String, List<Advisory>> active = advisoryService.activeAdvisories();
        if (active.isEmpty()) {
            return;
        }
        Instant leadEnd = now.plus(props.getNotification().getAdvisoryLead());
        LocalTime local = localTime(now);
        for (Recipient r : recipients) {
            for (String code : r.interest()) {
                for (Advisory a : active.getOrDefault(code, List.of())) {
                    NotificationType type = NotificationType.forAdvisory(a.type()).orElse(null);
                    if (type == null || !r.settings().allows(type) || a.level().compareTo(r.settings().minLevel()) < 0
                            || a.from().isAfter(leadEnd) || r.settings().quietFor(a.level(), local)) {
                        continue;
                    }
                    String base = PREFIX_ADVISORY + a.type() + ":" + code + ":" + localDate(a.from());
                    plan.add(base + ":" + a.level(), r.userId(), () -> advisoryEvent(type, code, a, base + ":" + a.level(), now));
                    plan.levels.put(base + ":" + a.level(), new LevelKey(base, a.level()));
                }
            }
        }
    }

    /**
     * Khung giờ đi làm (của người dùng, tại vị trí mặc định) bắt đầu trong rain-lead, chưa kết thúc, xác suất mưa lớn nhất từ
     * app.advisory.commute.notify-probability (ngưỡng gửi thông báo do nhóm chọn).
     */
    private void planRainAlerts(List<Recipient> recipients, Instant now, Plan plan) {
        Instant leadEnd = now.plus(props.getNotification().getRainLead());
        LocalTime local = localTime(now);
        ZoneId zone = zone();
        Map<String, List<CommuteOutlook>> outlooks = new HashMap<>();
        for (Recipient r : recipients) {
            if (!r.settings().allows(NotificationType.RAIN_ALERT) || r.settings().quietFor(AdvisoryLevel.INFO, local)) {
                continue;
            }
            List<CommuteOutlook> list = outlooks.computeIfAbsent(r.home() + "|" + r.windows(),
                    k -> advisoryService.commuteOutlook(r.home(), r.windows()));
            for (CommuteOutlook o : list) {
                if (o.maxPrecipitationProbability() == null
                        || o.maxPrecipitationProbability() < props.getAdvisory().getCommute().getNotifyProbability()) {
                    continue;
                }
                Instant start = o.date().atTime(CommuteWindowUtils.time(o.start())).atZone(zone).toInstant();
                Instant end = o.date().atTime(CommuteWindowUtils.time(o.end())).atZone(zone).toInstant();
                if (start.isAfter(leadEnd) || !end.isAfter(now)) {
                    continue;
                }
                String key = PREFIX_RAIN + r.home() + ":" + o.date() + ":" + o.start() + "-" + o.end();
                plan.add(key, r.userId(), () -> {
                    List<Object> params = List.of(regionName(r.home()),
                            CommuteWindowUtils.label(new CommuteWindow(o.start(), o.end())), o.date().format(DATE_LABEL),
                            o.maxPrecipitationProbability() == null ? 0.0 : o.maxPrecipitationProbability(), o.precipitationSum());
                    return event(NotificationType.RAIN_ALERT, AdvisoryLevel.INFO, KEY_RAIN, params, r.home(), key, now,
                            end.plus(props.getNotification().getRetention()));
                });
            }
        }
    }

    /** Bản tin hôm nay của vị trí mặc định cho người bật DAILY_SUMMARY (không trong giờ yên lặng). */
    private void planDailySummaries(List<Recipient> recipients, Instant now, Plan plan) {
        LocalDate today = localDate(now);
        LocalTime local = localTime(now);
        Map<String, Optional<DailyOutlook>> outlooks = new HashMap<>();
        for (Recipient r : recipients) {
            if (!r.settings().allows(NotificationType.DAILY_SUMMARY) || r.settings().quietFor(AdvisoryLevel.INFO, local)) {
                continue;
            }
            Optional<DailyOutlook> outlook = outlooks.computeIfAbsent(r.home(), code -> advisoryService.dailyOutlook(code, today));
            if (outlook.isEmpty()) {
                continue;
            }
            DailyOutlook o = outlook.get();
            String key = PREFIX_DAILY + r.home() + ":" + today;
            plan.add(key, r.userId(), () -> {
                Object highlight = o.advisories().isEmpty() ? NotificationTexts.ref(KEY_DAILY_NO_ADVISORY)
                        : NotificationTexts.ref(KEY_DAILY_ADVISORY, advisoryTitle(o.advisories().get(0)));
                List<Object> params = List.of(regionName(r.home()), today.format(DATE_LABEL), o.tempMin(), o.tempMax(),
                        o.maxPrecipitationProbability() == null ? 0.0 : o.maxPrecipitationProbability(), o.precipitationSum(),
                        highlight);
                Instant endOfDay = today.plusDays(1).atStartOfDay(zone()).toInstant();
                return event(NotificationType.DAILY_SUMMARY, AdvisoryLevel.INFO, KEY_DAILY, params, r.home(), key, now,
                        endOfDay.plus(props.getNotification().getRetention()));
            });
        }
    }

    /**
     * Bỏ sự kiện cảnh báo có mức thấp hơn một sự kiện cùng loại / tỉnh / ngày đã có (trong DB hoặc trong lượt này): mức tăng
     * (WARNING -> DANGER) được báo, mức giảm lại thì không báo thêm.
     */
    private void dropLowerLevels(Plan plan) {
        if (plan.levels.isEmpty()) {
            return;
        }
        Map<String, Set<String>> higherOf = new HashMap<>();
        Set<String> candidates = new HashSet<>();
        plan.levels.forEach((key, lk) -> {
            Set<String> higher = new HashSet<>();
            for (AdvisoryLevel l : AdvisoryLevel.values()) {
                if (l.compareTo(lk.level()) > 0) {
                    higher.add(lk.base() + ":" + l);
                }
            }
            higherOf.put(key, higher);
            candidates.addAll(higher);
        });
        if (candidates.isEmpty()) {
            return;
        }
        Set<String> present = new HashSet<>(plan.events.keySet());
        eventRepository.findKeysByDedupeKeyIn(candidates).forEach(e -> present.add(e.getDedupeKey()));
        higherOf.forEach((key, higher) -> {
            if (higher.stream().anyMatch(present::contains)) {
                plan.events.remove(key);
                plan.recipients.remove(key);
            }
        });
    }

    // ---------------------------------------------------------------- ghi

    /**
     * Ghi sự kiện (một lượt bulk theo dedupeKey) rồi thông báo của từng người (một lượt bulk); thông báo mới được đẩy tới điện
     * thoại (nền); trả số thông báo mới.
     */
    private int deliver(Plan plan, Instant now) {
        if (plan.events.isEmpty()) {
            return 0;
        }
        Map<String, NotificationEvent> saved = new HashMap<>();
        eventRepository.upsertByDedupeKey(plan.events.values()).forEach(e -> saved.put(e.getDedupeKey(), e));
        List<UserNotification> items = new ArrayList<>();
        plan.recipients.forEach((key, users) -> {
            NotificationEvent e = saved.get(key);
            if (e != null) {
                users.forEach(uid -> items.add(notificationMapper.toUserNotification(uid, e, now)));
            }
        });
        if (items.isEmpty()) {
            return 0;
        }
        List<UserNotification> created = userNotificationRepository.upsertAll(items);
        Map<String, NotificationEvent> byId = new HashMap<>();
        saved.values().forEach(e -> byId.put(e.getId(), e));
        pushService.pushCreated(created, byId);
        return created.size();
    }

    private NotificationEvent advisoryEvent(NotificationType type, String code, Advisory a, String key, Instant now) {
        List<Object> params = List.of(regionName(code), advisoryTitle(a), a.from().atZone(zone()).format(TIME_LABEL),
                a.to().atZone(zone()).format(TIME_LABEL));
        return event(type, a.level(), KEY_ADVISORY, params, code, key, now, a.to().plus(props.getNotification().getRetention()));
    }

    /** Sự kiện theo tỉnh: title / content lưu bản ngôn ngữ mặc định, link = forecast-link + mã tỉnh. */
    private NotificationEvent event(NotificationType type, AdvisoryLevel severity, String messageKey, List<Object> params,
                                    String regionCode, String dedupeKey, Instant now, Instant expiresAt) {
        return NotificationEvent.builder()
                .type(type)
                .severity(severity)
                .title(texts.defaultTitle(messageKey, params))
                .content(texts.defaultContent(messageKey, params))
                .messageKey(messageKey)
                .params(params)
                .regionCode(regionCode)
                .audience(NotificationAudience.REGION)
                .link(props.getNotification().getForecastLink() + regionCode)
                .dedupeKey(dedupeKey)
                .createdAt(now)
                .expiresAt(expiresAt)
                .build();
    }

    /** Tiêu đề cảnh báo dạng khóa lồng (advisory.&lt;loại&gt;[.danger].title, đối số peakValue). */
    private static Map<String, Object> advisoryTitle(Advisory a) {
        return NotificationTexts.ref(a.type().titleKey(a.level()), a.peakValue());
    }

    private String regionName(String code) {
        return catalog.province(code).map(UnitCatalog.ProvinceInfo::name).orElse(code);
    }

    private boolean isProvince(String code) {
        return code != null && catalog.province(code).isPresent();
    }

    private String firstProvince(String... codes) {
        for (String c : codes) {
            if (isProvince(c)) {
                return c;
            }
        }
        return null;
    }

    private static Instant updatedAt(UserLocationContext c) {
        return Objects.requireNonNullElse(c.getUpdatedAt(), Instant.EPOCH);
    }

    private ZoneId zone() {
        return ZoneId.of(props.getWeather().getTimezone());
    }

    private LocalTime localTime(Instant t) {
        return LocalTime.ofInstant(t, zone());
    }

    private LocalDate localDate(Instant t) {
        return LocalDate.ofInstant(t, zone());
    }

    /** Người nhận: cài đặt hiệu lực, vị trí mặc định, vùng quan tâm theo scope, khung giờ đi làm. */
    private record Recipient(String userId, NotificationSettings settings, String home, Set<String> interest,
                             List<CommuteWindow> windows) {
    }

    /** Khóa cảnh báo không kèm mức (loại / tỉnh / ngày) và mức. */
    private record LevelKey(String base, AdvisoryLevel level) {
    }

    /** Sự kiện cần có (theo dedupeKey, dựng một lần) và người nhận của từng sự kiện. */
    private static final class Plan {
        final Map<String, NotificationEvent> events = new LinkedHashMap<>();
        final Map<String, Set<String>> recipients = new LinkedHashMap<>();
        final Map<String, LevelKey> levels = new LinkedHashMap<>();

        void add(String key, String userId, Supplier<NotificationEvent> build) {
            events.computeIfAbsent(key, k -> build.get());
            recipients.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(userId);
        }
    }
}
