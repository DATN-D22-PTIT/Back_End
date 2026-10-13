package com.weather.service1.util;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * Định dạng thời gian trả về client: ISO-8601 theo giờ Việt Nam (+07:00).
 */
public final class TimeUtils {

    public static final ZoneOffset VN_OFFSET = ZoneOffset.ofHours(7);

    private TimeUtils() {
    }

    public static String iso(Instant instant) {
        return instant == null ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(instant.atOffset(VN_OFFSET));
    }

    /**
     * Giờ từ tham số ISO-8601 (có múi giờ "2026-10-07T15:00:00+07:00" / "...Z", hoặc giờ địa phương {@code zone}
     * "2026-10-07T15:00"), làm tròn xuống đầu giờ. Dấu "+" của múi giờ bị giải mã thành khoảng trắng (query không mã hóa) vẫn
     * được nhận. Sai định dạng -> {@link DateTimeParseException}.
     */
    public static Instant parseHour(String text, ZoneId zone) {
        String t = text.trim().replace(' ', '+');
        Instant instant;
        try {
            instant = OffsetDateTime.parse(t).toInstant();
        } catch (DateTimeParseException e) {
            instant = LocalDateTime.parse(t).atZone(zone).toInstant();
        }
        return instant.truncatedTo(ChronoUnit.HOURS);
    }
}
