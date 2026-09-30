package com.weather.service1.common;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Định dạng thời gian trả về client: ISO-8601 theo giờ Việt Nam (+07:00).
 */
public final class Times {

    public static final ZoneOffset VN_OFFSET = ZoneOffset.ofHours(7);

    private Times() {
    }

    public static String iso(Instant instant) {
        return instant == null ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(instant.atOffset(VN_OFFSET));
    }
}
