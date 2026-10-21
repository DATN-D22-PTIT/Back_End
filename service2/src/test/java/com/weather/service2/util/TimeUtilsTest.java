package com.weather.service2.util;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

/** Ngày kết thúc gửi Open-Meteo Archive không vượt quá ngày UTC hiện tại (Archive trả 400 nếu vượt). */
class TimeUtilsTest {

    @Test
    void sau_nua_dem_gio_viet_nam_lay_ngay_utc() {
        // 00:20 ngày 21/10 giờ VN = 17:20 ngày 20/10 UTC -> Archive chỉ nhận tới 20/10.
        Instant now = Instant.parse("2026-10-20T17:20:00Z");
        assertThat(TimeUtils.archiveEndDate(LocalDate.of(2026, 10, 21), now)).isEqualTo(LocalDate.of(2026, 10, 20));
    }

    @Test
    void ban_ngay_hai_ngay_trung_nhau_giu_nguyen() {
        // 12:20 ngày 21/10 giờ VN = 05:20 ngày 21/10 UTC.
        Instant now = Instant.parse("2026-10-21T05:20:00Z");
        assertThat(TimeUtils.archiveEndDate(LocalDate.of(2026, 10, 21), now)).isEqualTo(LocalDate.of(2026, 10, 21));
    }
}
