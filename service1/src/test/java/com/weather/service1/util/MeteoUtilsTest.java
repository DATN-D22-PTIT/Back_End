package com.weather.service1.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Điểm sương Magnus (Sonntag 1990: b = 17,62, c = 243,12 °C). */
class MeteoUtilsTest {

    @Test
    void dewPointMagnus() {
        assertThat(MeteoUtils.dewPoint(20.0, 100.0)).isEqualTo(20.0);
        assertThat(MeteoUtils.dewPoint(28.0, 70.0)).isEqualTo(22.0);
        assertThat(MeteoUtils.dewPoint(20.0, 95.0)).isEqualTo(19.2);
        assertThat(MeteoUtils.dewPoint(12.5, 50.0)).isEqualTo(2.3);
        // Độ ẩm > 100 tính như 100; thiếu dữ liệu / độ ẩm <= 0 -> null.
        assertThat(MeteoUtils.dewPoint(25.0, 104.0)).isEqualTo(25.0);
        assertThat(MeteoUtils.dewPoint(null, 70.0)).isNull();
        assertThat(MeteoUtils.dewPoint(25.0, null)).isNull();
        assertThat(MeteoUtils.dewPoint(25.0, 0.0)).isNull();
    }
}
