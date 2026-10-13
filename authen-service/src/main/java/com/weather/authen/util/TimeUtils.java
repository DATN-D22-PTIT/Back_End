package com.weather.authen.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;

/**
 * Đọc mốc thời gian của tham số lọc (from / to).
 */
public final class TimeUtils {

    private TimeUtils() {
    }

    /**
     * Nhận Instant (2026-10-09T01:00:00Z), có offset (2026-10-09T08:00:00+07:00), giờ địa phương không offset
     * (2026-10-09T08:00, theo {@code zone}) hoặc ngày (2026-10-09). Với ngày: {@code endOfDay} = false → đầu ngày,
     * true → mili giây cuối cùng của ngày.
     *
     * @throws DateTimeParseException nếu không đúng dạng nào
     */
    public static Instant parseBound(String value, boolean endOfDay, ZoneId zone) {
        // Dấu "+" của offset trong query string chưa encode bị đọc thành khoảng trắng.
        String v = value.trim().replace(' ', '+');
        try {
            return OffsetDateTime.parse(v).toInstant();
        } catch (DateTimeParseException ignored) {
            // thử dạng tiếp theo
        }
        try {
            return LocalDateTime.parse(v).atZone(zone).toInstant();
        } catch (DateTimeParseException ignored) {
            // thử dạng tiếp theo
        }
        LocalDate date = LocalDate.parse(v);
        return endOfDay
                ? date.plusDays(1).atStartOfDay(zone).toInstant().minusMillis(1)
                : date.atStartOfDay(zone).toInstant();
    }
}
