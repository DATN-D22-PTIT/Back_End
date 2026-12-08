package com.weather.service1.component;

import com.weather.service1.config.AppProperties;
import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.FloodLevel;
import com.weather.service1.model.RiverStation;
import com.weather.service1.model.SeaState;
import com.weather.service1.model.StormCategory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Thang trạng thái biển (WMO / Douglas), cấp bão (thang Việt Nam), mức lũ tương đối với ngưỡng mặc định của AppProperties. */
class HazardScalesTest {

    private final HazardScales scales = new HazardScales(new AppProperties());

    @ParameterizedTest
    @CsvSource({
            // Bảng WMO mã 3700: giá trị đúng cận thuộc mã thấp hơn.
            "0.0, CALM", "0.1, CALM", "0.11, SMOOTH", "0.5, SMOOTH", "0.51, SLIGHT", "1.25, SLIGHT", "1.26, MODERATE",
            "2.5, MODERATE", "2.51, ROUGH", "4.0, ROUGH", "4.01, VERY_ROUGH", "6.0, VERY_ROUGH", "6.01, HIGH", "9.0, HIGH",
            "9.01, VERY_HIGH", "14.0, VERY_HIGH", "14.01, PHENOMENAL", "20.0, PHENOMENAL"
    })
    void seaStateByWaveHeight(double wave, SeaState expected) {
        assertThat(scales.seaState(wave)).isEqualTo(expected);
    }

    @Test
    void seaWarningAtRoughAndDangerousWaves() {
        assertThat(scales.seaState(null)).isNull();
        assertThat(scales.seaWarning(null)).isNull();
        assertThat(scales.seaWarning(1.99)).isNull();
        assertThat(scales.seaWarning(2.0)).isEqualTo(AdvisoryLevel.WARNING);
        assertThat(scales.seaWarning(4.0)).isEqualTo(AdvisoryLevel.WARNING);
        assertThat(scales.seaWarning(4.01)).isEqualTo(AdvisoryLevel.DANGER);
    }

    @ParameterizedTest
    @CsvSource({
            // Cấp Beaufort (Met Office): km/h / 1,852 làm tròn; cấp 6 từ 22 hải lý/giờ, cấp 8 từ 34.
            "0, LOW", "39.8, LOW", "39.9, TROPICAL_DEPRESSION", "62.0, TROPICAL_DEPRESSION", "62.1, STORM", "250, STORM"
    })
    void stormCategoryByBeaufortForce(double windKmh, StormCategory expected) {
        assertThat(scales.stormCategory(windKmh)).isEqualTo(expected);
    }

    @Test
    void floodLevelAgainstStationPercentiles() {
        RiverStation.Thresholds t = new RiverStation.Thresholds(500.0, 1000.0, 2000.0, "2023-10-07", "2026-10-06", 1096, null);
        assertThat(scales.stormCategory(null)).isNull();
        assertThat(scales.floodLevel(999.9, t)).isEqualTo(FloodLevel.NORMAL);
        assertThat(scales.floodLevel(1000.0, t)).isEqualTo(FloodLevel.HIGH);
        assertThat(scales.floodLevel(1999.9, t)).isEqualTo(FloodLevel.HIGH);
        assertThat(scales.floodLevel(2000.0, t)).isEqualTo(FloodLevel.VERY_HIGH);
        assertThat(scales.floodLevel(null, t)).isNull();
        assertThat(scales.floodLevel(3000.0, null)).isNull();
        assertThat(scales.floodLevel(3000.0, new RiverStation.Thresholds(null, null, null, null, null, null, null))).isNull();
    }
}
