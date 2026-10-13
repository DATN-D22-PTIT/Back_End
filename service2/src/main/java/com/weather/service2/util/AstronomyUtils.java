package com.weather.service2.util;

import com.weather.service2.model.MoonPhase;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

/**
 * Tuần trăng theo công thức rút gọn của J. Meeus (Astronomical Algorithms, 2nd ed., chương 25 và 47-48): kinh độ hoàng đạo
 * của Mặt Trăng (6 số hạng tuần hoàn lớn nhất) và Mặt Trời (phương trình tâm), góc lệch (elongation) E = λ trăng − λ trời.
 * Sai số E khoảng 0,3°, tức thời điểm pha lệch dưới 1 giờ (đã đối chiếu: trăng tròn 26/10/2026 04:11 UTC,
 * trăng mới 10/10/2026 15:50 UTC). Không phụ thuộc vị trí quan sát (pha trăng như nhau trên toàn Việt Nam).
 */
public final class AstronomyUtils {

    /** Julian Day của mốc 1970-01-01T00:00Z. */
    private static final double JD_UNIX_EPOCH = 2_440_587.5;
    /** Julian Day của mốc J2000.0 (2000-01-01T12:00 TT). */
    private static final double JD_J2000 = 2_451_545.0;
    private static final double DAYS_PER_CENTURY = 36_525.0;
    private static final double SECONDS_PER_DAY = 86_400.0;
    /** Giờ địa phương lấy pha / độ sáng đại diện của ngày. */
    private static final LocalTime REPRESENTATIVE_TIME = LocalTime.NOON;

    private AstronomyUtils() {
    }

    /** Góc lệch Mặt Trăng - Mặt Trời theo kinh độ hoàng đạo, độ, trong [0, 360): 0 trăng mới, 180 trăng tròn. */
    public static double moonElongation(Instant instant) {
        double jd = instant.getEpochSecond() / SECONDS_PER_DAY + instant.getNano() / 1e9 / SECONDS_PER_DAY + JD_UNIX_EPOCH;
        double t = (jd - JD_J2000) / DAYS_PER_CENTURY;
        double d = normalize(297.8501921 + 445_267.1114034 * t);   // góc lệch trung bình của Mặt Trăng
        double m = normalize(357.5291092 + 35_999.0502909 * t);    // độ dị thường trung bình của Mặt Trời
        double mp = normalize(134.9633964 + 477_198.8675055 * t);  // độ dị thường trung bình của Mặt Trăng
        double f = normalize(93.2720950 + 483_202.0175233 * t);    // đối số vĩ độ của Mặt Trăng
        double lp = normalize(218.3164477 + 481_267.88123421 * t); // kinh độ trung bình của Mặt Trăng
        double moon = lp
                + 6.288774 * sin(mp)
                + 1.274027 * sin(2 * d - mp)
                + 0.658314 * sin(2 * d)
                + 0.213618 * sin(2 * mp)
                - 0.185116 * sin(m)
                - 0.114332 * sin(2 * f);
        double sunMean = 280.46646 + 36_000.76983 * t;
        double sunCenter = (1.914602 - 0.004817 * t) * sin(m) + 0.019993 * sin(2 * m) + 0.000289 * sin(3 * m);
        return normalize(moon - (sunMean + sunCenter));
    }

    /** Pha trăng 0..1 (0 trăng mới, 0.25 thượng huyền, 0.5 trăng tròn, 0.75 hạ huyền). */
    public static double moonPhase(Instant instant) {
        return moonElongation(instant) / 360.0;
    }

    /** Tỉ lệ đĩa trăng được chiếu sáng 0..1 = (1 − cos E) / 2. */
    public static double moonIllumination(Instant instant) {
        return (1 - Math.cos(Math.toRadians(moonElongation(instant)))) / 2;
    }

    /** Thời điểm đại diện của một ngày địa phương (12:00) để lấy pha / độ sáng. */
    public static Instant representativeInstant(LocalDate date, ZoneId zone) {
        return date.atTime(REPRESENTATIVE_TIME).atZone(zone).toInstant();
    }

    /**
     * Tuần trăng của ngày địa phương {@code date}: pha chính nếu thời điểm đúng của pha (E = 0/90/180/270°) rơi trong
     * [00:00, 24:00) của ngày đó (E luôn tăng), ngược lại là pha trung gian theo E lúc 12:00.
     */
    public static MoonPhase moonPhaseKey(LocalDate date, ZoneId zone) {
        double start = moonElongation(date.atStartOfDay(zone).toInstant());
        double end = moonElongation(date.plusDays(1).atStartOfDay(zone).toInstant());
        double span = normalize(end - start);
        MoonPhase[] principal = {MoonPhase.NEW, MoonPhase.FIRST_QUARTER, MoonPhase.FULL, MoonPhase.LAST_QUARTER};
        for (int q = 0; q < principal.length; q++) {
            double target = q * 90.0;
            // Khoảng E còn phải tăng để tới pha chính; nhỏ hơn mức tăng trong ngày thì pha rơi vào [00:00, 24:00).
            double ahead = normalize(target - start);
            if (ahead < span) {
                return principal[q];
            }
        }
        double noon = moonElongation(representativeInstant(date, zone));
        if (noon < 90) {
            return MoonPhase.WAXING_CRESCENT;
        }
        if (noon < 180) {
            return MoonPhase.WAXING_GIBBOUS;
        }
        return noon < 270 ? MoonPhase.WANING_GIBBOUS : MoonPhase.WANING_CRESCENT;
    }

    private static double sin(double degrees) {
        return Math.sin(Math.toRadians(degrees));
    }

    private static double normalize(double degrees) {
        double r = degrees % 360.0;
        return r < 0 ? r + 360.0 : r;
    }
}
