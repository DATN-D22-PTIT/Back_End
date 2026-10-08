package com.weather.service1.util;

import org.junit.jupiter.api.Test;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StatsTimeUtilsTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    @Test
    void percentileInterpolatesLinearly() {
        double[] values = {5, 1, 4, 2, 3};
        assertThat(StatsUtils.percentile(values, 0.5)).isEqualTo(3.0);
        assertThat(StatsUtils.percentile(values, 0.9)).isEqualTo(4.6, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(StatsUtils.percentile(values, 0.0)).isEqualTo(1.0);
        assertThat(StatsUtils.percentile(values, 1.0)).isEqualTo(5.0);
        assertThat(StatsUtils.percentile(new double[]{7}, 0.98)).isEqualTo(7.0);
        assertThat(StatsUtils.percentile(new double[0], 0.5)).isNull();
        // Không sửa mảng đầu vào.
        assertThat(values).containsExactly(5, 1, 4, 2, 3);
    }

    @Test
    void parseHourAcceptsOffsetLocalAndDecodedPlus() {
        Instant expected = Instant.parse("2026-10-07T08:00:00Z");
        assertThat(TimeUtils.parseHour("2026-10-07T15:00:00+07:00", VN)).isEqualTo(expected);
        assertThat(TimeUtils.parseHour("2026-10-07T15:00:00 07:00", VN)).isEqualTo(expected);
        assertThat(TimeUtils.parseHour("2026-10-07T08:00:00Z", VN)).isEqualTo(expected);
        assertThat(TimeUtils.parseHour(" 2026-10-07T15:45 ", VN)).isEqualTo(expected);
        assertThatThrownBy(() -> TimeUtils.parseHour("15h", VN)).isInstanceOf(DateTimeException.class);
    }
}
