package com.weather.service1.util;

import com.weather.commons.exception.AppException;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.AdvisoryType;
import com.weather.service1.model.NotificationScope;
import com.weather.service1.model.NotificationSettings;
import com.weather.service1.model.NotificationType;
import com.weather.service1.model.QuietHours;
import org.junit.jupiter.api.Test;

import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Giờ yên lặng (cả khung qua nửa đêm), vai trò trong access token, ánh xạ loại cảnh báo -> loại thông báo. */
class NotificationSupportTest {

    @Test
    void quietHoursSameDayAndOvernight() {
        QuietHours night = new QuietHours(true, "22:00", "06:00");
        assertThat(night.covers(LocalTime.of(23, 30))).isTrue();
        assertThat(night.covers(LocalTime.of(0, 0))).isTrue();
        assertThat(night.covers(LocalTime.of(5, 59))).isTrue();
        assertThat(night.covers(LocalTime.of(6, 0))).isFalse();
        assertThat(night.covers(LocalTime.of(21, 59))).isFalse();
        QuietHours lunch = new QuietHours(true, "12:00", "13:30");
        assertThat(lunch.covers(LocalTime.of(12, 0))).isTrue();
        assertThat(lunch.covers(LocalTime.of(13, 30))).isFalse();
        assertThat(new QuietHours(false, "00:00", "23:59").covers(LocalTime.NOON)).isFalse();
        assertThat(new QuietHours(true, "08:00", "08:00").covers(LocalTime.of(8, 0))).isFalse();
        assertThat(new QuietHours(true, "8:00", "09:00").covers(LocalTime.of(8, 30))).isFalse();

        NotificationSettings s = new NotificationSettings(true, Map.of(NotificationType.SYSTEM, true), NotificationScope.FAVORITES,
                AdvisoryLevel.WARNING, night, null, null);
        assertThat(s.quietFor(AdvisoryLevel.WARNING, LocalTime.of(23, 0))).isTrue();
        assertThat(s.quietFor(AdvisoryLevel.DANGER, LocalTime.of(23, 0))).isFalse();
        assertThat(s.quietFor(AdvisoryLevel.INFO, LocalTime.NOON)).isFalse();
        assertThat(s.allows(NotificationType.SYSTEM)).isTrue();
        assertThat(s.allows(NotificationType.RAIN_ALERT)).isFalse();
    }

    @Test
    void rolesHeader() {
        assertThat(CurrentUserUtils.hasRole(List.of("USER", "ADMIN"), "ADMIN")).isTrue();
        assertThat(CurrentUserUtils.hasRole(List.of(" user ", " role_admin "), "ADMIN")).isTrue();
        assertThat(CurrentUserUtils.hasRole(List.of("USER", "ADMINISTRATOR"), "ADMIN")).isFalse();
        assertThat(CurrentUserUtils.hasRole(List.of(), "ADMIN")).isFalse();
        assertThat(CurrentUserUtils.hasRole(null, "ADMIN")).isFalse();
        assertThatThrownBy(() -> CurrentUserUtils.requireRole("u1", List.of("USER"), "ADMIN"))
                .isInstanceOf(AppException.class).hasMessage("error.forbidden");
        assertThatThrownBy(() -> CurrentUserUtils.requireRole(" ", List.of("ADMIN"), "ADMIN"))
                .isInstanceOf(AppException.class).hasMessage("error.unauthorized");
        assertThat(CurrentUserUtils.requireRole(" u1 ", List.of("ADMIN"), "ADMIN")).isEqualTo("u1");
    }

    @Test
    void advisoryTypesMapToNotificationTypes() {
        for (AdvisoryType t : AdvisoryType.values()) {
            NotificationType expected = switch (t) {
                case HEAT, HEAT_SEVERE, HEAT_EXTREME, COLD, COLD_SEVERE -> NotificationType.TEMPERATURE_ALERT;
                case HUMID -> null;
                default -> NotificationType.SEVERE_WEATHER;
            };
            assertThat(NotificationType.forAdvisory(t).orElse(null)).as(t.name()).isEqualTo(expected);
        }
        assertThat(NotificationType.USER_TYPES).doesNotContain(NotificationType.SIMULATION).hasSize(5);
    }
}
