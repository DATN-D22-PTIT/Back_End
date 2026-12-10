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
 * Giờ trăng mọc / lặn ({@link #moonRiseSet}) phụ thuộc vị trí: thêm vĩ độ hoàng đạo, khoảng cách (Meeus ch. 47), tọa độ
 * xích đạo, giờ sao (ch. 12) và độ cao chuẩn h0 (ch. 15).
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
    /** Bán kính xích đạo Trái Đất (km), tính thị sai chân trời của Mặt Trăng. */
    private static final double EARTH_RADIUS_KM = 6_378.14;
    /** Bước dò độ cao Mặt Trăng khi tìm giờ mọc / lặn (phút). */
    private static final int MOON_SCAN_MINUTES = 10;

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

    /**
     * Vị trí biểu kiến của Mặt Trăng (Meeus ch. 47, các số hạng lớn nhất): kinh độ / vĩ độ hoàng đạo (độ) và khoảng cách
     * tới tâm Trái Đất (km).
     */
    private static double[] moonEcliptic(double t) {
        double d = normalize(297.8501921 + 445_267.1114034 * t);
        double m = normalize(357.5291092 + 35_999.0502909 * t);
        double mp = normalize(134.9633964 + 477_198.8675055 * t);
        double f = normalize(93.2720950 + 483_202.0175233 * t);
        double lp = normalize(218.3164477 + 481_267.88123421 * t);
        double lon = lp
                + 6.288774 * sin(mp)
                + 1.274027 * sin(2 * d - mp)
                + 0.658314 * sin(2 * d)
                + 0.213618 * sin(2 * mp)
                - 0.185116 * sin(m)
                - 0.114332 * sin(2 * f)
                + 0.058793 * sin(2 * d - 2 * mp)
                + 0.057066 * sin(2 * d - m - mp)
                + 0.053322 * sin(2 * d + mp)
                + 0.045758 * sin(2 * d - m);
        double lat = 5.128122 * sin(f)
                + 0.280602 * sin(mp + f)
                + 0.277693 * sin(mp - f)
                + 0.173237 * sin(2 * d - f)
                + 0.055413 * sin(2 * d - mp + f)
                + 0.046271 * sin(2 * d - mp - f);
        double dist = 385_000.56
                - 20_905.355 * cos(mp)
                - 3_699.111 * cos(2 * d - mp)
                - 2_955.968 * cos(2 * d)
                - 569.925 * cos(2 * mp);
        return new double[]{normalize(lon), lat, dist};
    }

    /** Julian Day của một thời điểm. */
    private static double julianDay(Instant instant) {
        return instant.getEpochSecond() / SECONDS_PER_DAY + instant.getNano() / 1e9 / SECONDS_PER_DAY + JD_UNIX_EPOCH;
    }

    /**
     * Độ cao của tâm Mặt Trăng so với chân trời (độ, địa tâm, chưa trừ khúc xạ / thị sai) tại vĩ độ {@code lat}, kinh độ
     * {@code lon} (độ, Đông dương), kèm h0 của thời điểm đó: h0 = 0,7275·π − 0°34′ (Meeus ch. 15, π là thị sai chân trời).
     */
    private static double[] moonAltitude(Instant instant, double lat, double lon) {
        double jd = julianDay(instant);
        double t = (jd - JD_J2000) / DAYS_PER_CENTURY;
        double[] ecl = moonEcliptic(t);
        double eps = 23.439291 - 0.0130042 * t; // độ nghiêng hoàng đạo trung bình (Meeus 22.2, rút gọn)
        double ra = Math.toDegrees(Math.atan2(sin(ecl[0]) * cos(eps) - Math.tan(Math.toRadians(ecl[1])) * sin(eps), cos(ecl[0])));
        double dec = Math.toDegrees(Math.asin(sin(ecl[1]) * cos(eps) + cos(ecl[1]) * sin(eps) * sin(ecl[0])));
        double gmst = normalize(280.46061837 + 360.98564736629 * (jd - JD_J2000)); // Meeus 12.4
        double hourAngle = gmst + lon - ra;
        double alt = Math.toDegrees(Math.asin(sin(lat) * sin(dec) + cos(lat) * cos(dec) * cos(hourAngle)));
        double parallax = Math.toDegrees(Math.asin(EARTH_RADIUS_KM / ecl[2]));
        return new double[]{alt, 0.7275 * parallax - 34.0 / 60.0};
    }

    /**
     * Giờ trăng mọc và trăng lặn trong ngày địa phương {@code date} tại (lat, lon): thời điểm mép trên đĩa trăng chạm chân
     * trời (Meeus ch. 15 - dò độ cao mỗi {@value #MOON_SCAN_MINUTES} phút rồi chia đôi khoảng tới dưới 1 phút). Có ngày trăng
     * không mọc hoặc không lặn (chu kỳ ~24 giờ 50 phút) -> phần tử tương ứng null. Mảng {mọc, lặn}.
     */
    public static Instant[] moonRiseSet(LocalDate date, ZoneId zone, double lat, double lon) {
        Instant start = date.atStartOfDay(zone).toInstant();
        Instant end = date.plusDays(1).atStartOfDay(zone).toInstant();
        Instant rise = null;
        Instant set = null;
        Instant prev = start;
        double prevH = aboveHorizon(prev, lat, lon);
        while (prev.isBefore(end)) {
            Instant next = prev.plusSeconds(MOON_SCAN_MINUTES * 60L);
            if (next.isAfter(end)) {
                next = end;
            }
            double nextH = aboveHorizon(next, lat, lon);
            if (prevH < 0 && nextH >= 0 && rise == null) {
                rise = bisect(prev, next, lat, lon);
            } else if (prevH >= 0 && nextH < 0 && set == null) {
                set = bisect(prev, next, lat, lon);
            }
            prev = next;
            prevH = nextH;
        }
        return new Instant[]{rise, set};
    }

    private static double aboveHorizon(Instant instant, double lat, double lon) {
        double[] a = moonAltitude(instant, lat, lon);
        return a[0] - a[1];
    }

    /** Chia đôi khoảng [a, b] (độ cao đổi dấu) tới khi còn dưới 30 giây; làm tròn về phút. */
    private static Instant bisect(Instant a, Instant b, double lat, double lon) {
        double ha = aboveHorizon(a, lat, lon);
        while (b.getEpochSecond() - a.getEpochSecond() > 30) {
            Instant mid = a.plusSeconds((b.getEpochSecond() - a.getEpochSecond()) / 2);
            double hm = aboveHorizon(mid, lat, lon);
            if ((ha < 0) == (hm < 0)) {
                a = mid;
                ha = hm;
            } else {
                b = mid;
            }
        }
        long mid = (a.getEpochSecond() + b.getEpochSecond()) / 2;
        return Instant.ofEpochSecond(Math.round(mid / 60.0) * 60);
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

    private static double cos(double degrees) {
        return Math.cos(Math.toRadians(degrees));
    }

    private static double sin(double degrees) {
        return Math.sin(Math.toRadians(degrees));
    }

    private static double normalize(double degrees) {
        double r = degrees % 360.0;
        return r < 0 ? r + 360.0 : r;
    }
}
