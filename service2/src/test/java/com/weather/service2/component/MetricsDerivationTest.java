package com.weather.service2.component;

import com.weather.service2.config.AppProperties;
import com.weather.service2.model.DailyMetrics;
import com.weather.service2.model.MoonPhase;
import com.weather.service2.model.ThunderRisk;
import com.weather.service2.model.WeatherMetrics;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MetricsDerivationTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final MetricsDerivation derivation = new MetricsDerivation(new ThunderRiskRules(new AppProperties()));

    @Test
    void gio_tinh_chan_may_va_nguy_co_dong() {
        WeatherMetrics m = derivation.hourly(WeatherMetrics.builder().temp(30.0).dewPoint(22.0)
                .cape(2600.0).liftedIndex(-3.0).precipitationProbability(0.7).weatherCode(80).build());
        assertThat(m.cloudBase()).isEqualTo(1000.0);
        assertThat(m.thunderRisk()).isEqualTo(ThunderRisk.VERY_HIGH);
        assertThat(m.temp()).isEqualTo(30.0);
    }

    @Test
    void chan_may_khong_am_va_thieu_so_lieu_thi_null() {
        assertThat(derivation.hourly(WeatherMetrics.builder().temp(20.0).dewPoint(20.4).build()).cloudBase())
                .isEqualTo(0.0);
        WeatherMetrics missing = derivation.hourly(WeatherMetrics.builder().temp(20.0).build());
        assertThat(missing.cloudBase()).isNull();
        assertThat(missing.thunderRisk()).isNull();
        assertThat(derivation.hourly(null)).isNull();
    }

    @Test
    void ngay_tong_hop_tu_so_lieu_gio_va_giu_chi_so_api() {
        List<WeatherMetrics> hours = new ArrayList<>();
        for (int h = 0; h < 24; h++) {
            hours.add(derivation.hourly(WeatherMetrics.builder()
                    .temp(25.0).dewPoint(20.0 + (h % 2))
                    .humidity(60.0 + h)
                    .windSpeed(2 + 0.25 * h)
                    .pressure(1012 + 0.5 * h)
                    .cloudCover(h < 12 ? 100.0 : 0.0)
                    .visibility(10_000 - 100.0 * h)
                    .cape(200.0 * h).liftedIndex(0.0).precipitationProbability(0.5).weatherCode(61)
                    .build()));
        }
        hours.add(null);
        hours.add(WeatherMetrics.builder().build());
        DailyMetrics api = DailyMetrics.builder().tempMax(31.0).windSpeedMax(8.0)
                .sunrise(Instant.parse("2026-10-25T22:49:00Z")).build();

        DailyMetrics d = derivation.daily(api, LocalDate.of(2026, 10, 26), VN, hours);

        assertThat(d.tempMax()).isEqualTo(31.0);
        assertThat(d.windSpeedMax()).isEqualTo(8.0);
        assertThat(d.sunrise()).isEqualTo(Instant.parse("2026-10-25T22:49:00Z"));
        assertThat(d.humidityAvg()).isEqualTo(71.5);
        assertThat(d.humidityMin()).isEqualTo(60.0);
        assertThat(d.humidityMax()).isEqualTo(83.0);
        // Trung bình giờ (4,875 m/s), không phải gió lớn nhất của API (8 m/s).
        assertThat(d.windSpeedAvg()).isEqualTo(4.88);
        assertThat(d.dewPointMean()).isEqualTo(20.5);
        assertThat(d.pressureMean()).isEqualTo(1017.8);
        assertThat(d.pressureMin()).isEqualTo(1012.0);
        assertThat(d.cloudCoverMean()).isEqualTo(50.0);
        assertThat(d.visibilityMin()).isEqualTo(7700.0);
        assertThat(d.capeMax()).isEqualTo(4600.0);
        assertThat(d.thunderRisk()).isEqualTo(ThunderRisk.VERY_HIGH);
        assertThat(d.moonPhaseKey()).isEqualTo(MoonPhase.FULL);
        assertThat(d.moonIllumination()).isGreaterThan(0.99);
        assertThat(d.moonPhase()).isBetween(0.48, 0.52);
    }

    @Test
    void ngay_khong_co_so_lieu_gio_thi_chi_so_tong_hop_null() {
        DailyMetrics d = derivation.daily(null, LocalDate.of(2026, 10, 10), VN, List.of());
        assertThat(d.humidityAvg()).isNull();
        assertThat(d.windSpeedAvg()).isNull();
        assertThat(d.pressureMin()).isNull();
        assertThat(d.thunderRisk()).isNull();
        assertThat(d.moonPhaseKey()).isEqualTo(MoonPhase.NEW);
    }
}
