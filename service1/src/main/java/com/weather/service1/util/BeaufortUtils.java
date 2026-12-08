package com.weather.service1.util;

/**
 * Cấp gió Beaufort theo bảng của Met Office (Anh, https://weather.metoffice.gov.uk/guides/coast-and-sea/beaufort-scale): cận
 * dưới (hải lý/giờ) của cấp 0..12. Quy đổi tốc độ sang hải lý/giờ (1 hải lý = 1852 m), làm tròn tới số nguyên rồi tra bảng
 * (bảng km/h, m/s của nguồn làm tròn nên chồng lấn). Xem docs/tieu-chuan-khi-tuong.md.
 */
public final class BeaufortUtils {

    /** Cận dưới (hải lý/giờ) của cấp 0..12. */
    private static final int[] LOWER_KNOTS = {0, 1, 4, 7, 11, 17, 22, 28, 34, 41, 48, 56, 64};
    private static final double KM_PER_NAUTICAL_MILE = 1.852;

    private BeaufortUtils() {
    }

    /** Cấp Beaufort (0-12) của tốc độ gió {@code kmh} (km/h). */
    public static int forceFromKmh(double kmh) {
        long knots = Math.round(kmh / KM_PER_NAUTICAL_MILE);
        int force = 0;
        for (int n = 0; n < LOWER_KNOTS.length; n++) {
            if (knots >= LOWER_KNOTS[n]) {
                force = n;
            }
        }
        return force;
    }
}
