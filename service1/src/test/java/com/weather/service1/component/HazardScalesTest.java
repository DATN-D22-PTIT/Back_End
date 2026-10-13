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
            "0.0, CALM", "0.09, CALM", "0.1, SMOOTH", "0.49, SMOOTH", "0.5, SLIGHT", "1.24, SLIGHT", "1.25, MODERATE",
            "2.49, MODERATE", "2.5, ROUGH", "3.99, ROUGH", "4.0, VERY_ROUGH", "5.99, VERY_ROUGH", "6.0, HIGH", "8.99, HIGH",
            "9.0, VERY_HIGH", "13.99, VERY_HIGH", "14.0, PHENOMENAL", "20.0, PHENOMENAL"
    })
    void seaStateByWaveHeight(double wave, SeaState expected) {
        assertThat(scales.seaState(wave)).isEqualTo(expected);
    }

    @Test
    void seaWarningAtRoughAndDangerousWaves() {
        assertThat(scales.seaState(null)).isNull();
        assertThat(scales.seaWarning(null)).isNull();
        assertThat(scales.seaWarning(2.49)).isNull();
        assertThat(scales.seaWarning(2.5)).isEqualTo(AdvisoryLevel.WARNING);
        assertThat(scales.seaWarning(3.99)).isEqualTo(AdvisoryLevel.WARNING);
        assertThat(scales.seaWarning(4.0)).isEqualTo(AdvisoryLevel.DANGER);
    }

    @ParameterizedTest
    @CsvSource({
            "0, LOW", "38.9, LOW", "39, TROPICAL_DEPRESSION", "61.9, TROPICAL_DEPRESSION", "62, STORM", "88.9, STORM",
            "89, SEVERE_STORM", "117.9, SEVERE_STORM", "118, VERY_SEVERE_STORM", "149.9, VERY_SEVERE_STORM",
            "150, SUPER_TYPHOON", "250, SUPER_TYPHOON"
    })
    void stormCategoryByVietnameseScale(double windKmh, StormCategory expected) {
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
