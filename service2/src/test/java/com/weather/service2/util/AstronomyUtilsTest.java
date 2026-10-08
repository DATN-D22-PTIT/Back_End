package com.weather.service2.util;

import com.weather.service2.model.MoonPhase;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Mốc đối chiếu (giờ UTC, bảng pha trăng 2026 của moongiant.com / timeanddate.com): hạ huyền 03/10 13:25, trăng mới
 * 10/10 15:50, thượng huyền 18/10 16:12, trăng tròn 26/10 04:11; trăng tròn 03/03 (nguyệt thực toàn phần);
 * trăng mới 12/08 khoảng 17:37 (nhật thực toàn phần).
 */
class AstronomyUtilsTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Test
    void trang_tron_26_10_2026() {
        LocalDate d = LocalDate.of(2026, 10, 26);
        assertThat(AstronomyUtils.moonPhaseKey(d, VN)).isEqualTo(MoonPhase.FULL);
        var noon = AstronomyUtils.representativeInstant(d, VN);
        assertThat(AstronomyUtils.moonPhase(noon)).isCloseTo(0.5, within(0.02));
        assertThat(AstronomyUtils.moonIllumination(noon)).isGreaterThan(0.99);
        // Ngày sáng nhất trong khoảng ±3 ngày lệch tối đa 1 ngày so với mốc.
        assertThat(brightestDay(d.minusDays(3), d.plusDays(3))).isBetween(d.minusDays(1), d.plusDays(1));
    }

    @Test
    void trang_moi_10_10_2026() {
        LocalDate d = LocalDate.of(2026, 10, 10);
        assertThat(AstronomyUtils.moonPhaseKey(d, VN)).isEqualTo(MoonPhase.NEW);
        assertThat(AstronomyUtils.moonIllumination(AstronomyUtils.representativeInstant(d, VN))).isLessThan(0.02);
    }

    @Test
    void thuong_huyen_va_ha_huyen_thang_10_2026() {
        assertThat(AstronomyUtils.moonPhaseKey(LocalDate.of(2026, 10, 18), VN)).isEqualTo(MoonPhase.FIRST_QUARTER);
        assertThat(AstronomyUtils.moonPhaseKey(LocalDate.of(2026, 10, 3), VN)).isEqualTo(MoonPhase.LAST_QUARTER);
        assertThat(AstronomyUtils.moonIllumination(AstronomyUtils.representativeInstant(LocalDate.of(2026, 10, 18), VN)))
                .isCloseTo(0.5, within(0.1));
    }

    @Test
    void trang_tron_nguyet_thuc_03_03_2026_va_trang_moi_nhat_thuc_12_08_2026() {
        assertThat(AstronomyUtils.moonPhaseKey(LocalDate.of(2026, 3, 3), VN)).isEqualTo(MoonPhase.FULL);
        // 17:37 UTC ngày 12/08 = 00:37 ngày 13/08 giờ Việt Nam: theo UTC là ngày 12, theo VN là ngày 12 hoặc 13 (±1 ngày).
        assertThat(AstronomyUtils.moonPhaseKey(LocalDate.of(2026, 8, 12), ZoneOffset.UTC)).isEqualTo(MoonPhase.NEW);
        long newDays = List.of(LocalDate.of(2026, 8, 12), LocalDate.of(2026, 8, 13)).stream()
                .filter(d -> AstronomyUtils.moonPhaseKey(d, VN) == MoonPhase.NEW).count();
        assertThat(newDays).isEqualTo(1);
    }

    @Test
    void pha_trung_gian_va_moi_chu_ky_mot_ngay_cho_moi_pha_chinh() {
        assertThat(AstronomyUtils.moonPhaseKey(LocalDate.of(2026, 10, 7), VN)).isEqualTo(MoonPhase.WANING_CRESCENT);
        assertThat(AstronomyUtils.moonPhaseKey(LocalDate.of(2026, 10, 14), VN)).isEqualTo(MoonPhase.WAXING_CRESCENT);
        assertThat(AstronomyUtils.moonPhaseKey(LocalDate.of(2026, 10, 22), VN)).isEqualTo(MoonPhase.WAXING_GIBBOUS);
        assertThat(AstronomyUtils.moonPhaseKey(LocalDate.of(2026, 10, 30), VN)).isEqualTo(MoonPhase.WANING_GIBBOUS);
        List<MoonPhase> month = new ArrayList<>();
        for (LocalDate d = LocalDate.of(2026, 10, 1); d.isBefore(LocalDate.of(2026, 10, 29)); d = d.plusDays(1)) {
            month.add(AstronomyUtils.moonPhaseKey(d, VN));
        }
        assertThat(month).containsOnlyOnce(MoonPhase.NEW, MoonPhase.FIRST_QUARTER, MoonPhase.FULL, MoonPhase.LAST_QUARTER);
    }

    @Test
    void pha_tang_dan_trong_khoang_0_1() {
        double prev = -1;
        for (int h = 0; h < 24 * 6; h += 6) {
            double phase = AstronomyUtils.moonPhase(
                    LocalDate.of(2026, 10, 11).atStartOfDay(VN).toInstant().plusSeconds(h * 3600L));
            assertThat(phase).isBetween(0.0, 1.0).isGreaterThan(prev);
            prev = phase;
        }
    }

    private static LocalDate brightestDay(LocalDate from, LocalDate to) {
        LocalDate best = from;
        double bestValue = -1;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            double v = AstronomyUtils.moonIllumination(AstronomyUtils.representativeInstant(d, VN));
            if (v > bestValue) {
                bestValue = v;
                best = d;
            }
        }
        return best;
    }
}
