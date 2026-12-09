package com.weather.service2.util;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Giờ trăng mọc / lặn tại Hà Nội (21,03°N, 105,85°E), đối chiếu bảng tháng 12/2026 của timeanddate.com
 * (https://www.timeanddate.com/moon/vietnam/hanoi?month=12&year=2026, giờ địa phương, làm tròn phút). Cho lệch tối đa
 * 3 phút (công thức rút gọn của Meeus, tâm tỉnh khác điểm của bảng một chút).
 */
class MoonRiseSetTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final double LAT = 21.03;
    private static final double LON = 105.85;
    private static final Duration TOLERANCE = Duration.ofMinutes(3);

    @Test
    void khop_bang_timeanddate_thang_12_2026() {
        check(3, "01:05", "13:14");
        check(5, "02:52", "14:24");
        check(9, "06:30", "17:19");
        check(12, "08:54", "19:58");
        check(15, "10:44", "22:33");
    }

    @Test
    void ngay_trang_khong_moc() {
        // 01/12/2026: trăng mọc lúc 23:xx ngày 30/11 và 00:11 ngày 02/12 -> trong ngày không mọc.
        Instant[] rs = AstronomyUtils.moonRiseSet(LocalDate.of(2026, 12, 1), VN, LAT, LON);
        assertThat(rs[0]).isNull();
        near(rs[1], LocalDate.of(2026, 12, 1), "12:05");
    }

    private static void check(int day, String rise, String set) {
        LocalDate date = LocalDate.of(2026, 12, day);
        Instant[] rs = AstronomyUtils.moonRiseSet(date, VN, LAT, LON);
        near(rs[0], date, rise);
        near(rs[1], date, set);
    }

    private static void near(Instant actual, LocalDate date, String expected) {
        Instant want = date.atTime(LocalTime.parse(expected)).atZone(VN).toInstant();
        assertThat(actual).as("%s %s", date, expected).isNotNull();
        assertThat(Duration.between(want, actual).abs()).as("%s: %s vs %s", date, actual.atZone(VN).toLocalTime(), expected)
                .isLessThanOrEqualTo(TOLERANCE);
    }
}
