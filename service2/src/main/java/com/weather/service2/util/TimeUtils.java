package com.weather.service2.util;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Tiện ích thời gian: mọi ranh giới "ngày" tính theo múi giờ cấu hình (app.forecast.timezone). */
public final class TimeUtils {

    public static final String DEFAULT_ZONE = "Asia/Ho_Chi_Minh";

    private TimeUtils() {
    }

    public static ZoneId zone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (RuntimeException e) {
            return ZoneId.of(DEFAULT_ZONE);
        }
    }

    /** ISO-8601 kèm offset theo múi giờ (vd. 2026-10-05T14:00:00+07:00). */
    public static String iso(Instant instant, ZoneId zone) {
        return instant == null ? null : DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(instant.atZone(zone));
    }

    public static LocalDate date(Instant instant, ZoneId zone) {
        return instant == null ? null : instant.atZone(zone).toLocalDate();
    }

    public static Instant startOfDay(LocalDate date, ZoneId zone) {
        return date.atStartOfDay(zone).toInstant();
    }

    /**
     * Ngày kết thúc hợp lệ cho Open-Meteo Archive: API chỉ nhận end_date tới ngày hiện tại theo giờ UTC (quá -> 400
     * "end_date is out of allowed range"). Giờ Việt Nam đi trước UTC 7 tiếng nên từ 00:00 tới 07:00 "hôm nay" địa phương
     * đã sang ngày mới trong khi UTC chưa -> lấy ngày nhỏ hơn.
     */
    public static LocalDate archiveEndDate(LocalDate localToday, Instant now) {
        LocalDate utcToday = now.atOffset(ZoneOffset.UTC).toLocalDate();
        return localToday.isAfter(utcToday) ? utcToday : localToday;
    }
}
