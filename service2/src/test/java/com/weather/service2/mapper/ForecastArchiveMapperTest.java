package com.weather.service2.mapper;

import com.weather.service2.model.ForecastArchive;
import com.weather.service2.model.HourlyForecast;
import com.weather.service2.model.WeatherMetrics;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ForecastArchiveMapperTest {

    private final ForecastArchiveMapper mapper = new ForecastArchiveMapper();
    private final Instant issuedAt = Instant.parse("2026-10-20T03:17:42.123Z");
    private final Instant created = Instant.parse("2026-10-20T03:17:43Z");

    /** Các mốc giờ từ 00:00 UTC, nhiệt độ = chỉ số giờ. */
    private static List<HourlyForecast> hours(int n) {
        List<HourlyForecast> out = new ArrayList<>();
        Instant t0 = Instant.parse("2026-10-20T00:00:00Z");
        for (int i = 0; i < n; i++) {
            out.add(HourlyForecast.builder()
                    .forecastTime(t0.plus(Duration.ofHours(i)))
                    .metrics(WeatherMetrics.builder().temp((double) i).humidity(50.0 + i).precipitation(0.1)
                            .windSpeed(2.0).pressure(1010.0).cloudCover(40.0).dewPoint(20.0).windDirection(90.0)
                            .windGusts(6.0).weatherCode(3).build())
                    .build());
        }
        return out;
    }

    @Test
    void chuoi_bat_dau_tu_gio_phat_hanh_va_cat_theo_max_lead() {
        ForecastArchive a = mapper.toArchive("01", issuedAt, hours(240), 72, created).orElseThrow();

        assertThat(a.getStartTime()).isEqualTo(Instant.parse("2026-10-20T03:00:00Z"));
        assertThat(a.getIssuedAt()).isEqualTo(issuedAt);
        assertThat(a.getLeadHours()).isEqualTo(72);
        assertThat(a.getStepHours()).isEqualTo(1);
        assertThat(a.getSourceType()).isEqualTo("EXTERNAL_API");
        assertThat(a.getSourceCode()).isEqualTo("OPEN_METEO");
        assertThat(a.getMetricsVersion()).isEqualTo(2);
        assertThat(a.getCreatedAt()).isEqualTo(created);
        assertThat(a.getSeries().temp()).hasSize(72);
        assertThat(a.getSeries().temp().get(0)).isEqualTo(3.0);
        assertThat(a.getSeries().temp().get(71)).isEqualTo(74.0);
        assertThat(a.getSeries().humidity().get(0)).isEqualTo(53.0);
        assertThat(a.getSeries().weatherCode()).hasSize(72).containsOnly(3);
    }

    @Test
    void it_gio_hon_max_lead_thi_lead_bang_so_gio_con_lai() {
        ForecastArchive a = mapper.toArchive("01", issuedAt, hours(10), 72, created).orElseThrow();
        // Mốc cuối 09:00, bắt đầu 03:00 -> 7 giờ.
        assertThat(a.getLeadHours()).isEqualTo(7);
        assertThat(a.getSeries().pressure()).hasSize(7);
    }

    @Test
    void gio_thieu_trong_luot_la_null_o_moi_mang() {
        List<HourlyForecast> list = hours(10);
        list.remove(5);
        ForecastArchive a = mapper.toArchive("01", issuedAt, list, 5, created).orElseThrow();
        assertThat(a.getLeadHours()).isEqualTo(5);
        assertThat(a.getSeries().temp()).containsExactly(3.0, 4.0, null, 6.0, 7.0);
        assertThat(a.getSeries().weatherCode().get(2)).isNull();
    }

    @Test
    void khong_co_gio_tu_luc_phat_hanh_thi_khong_luu() {
        assertThat(mapper.toArchive("01", issuedAt, hours(3), 72, created)).isEmpty();
        assertThat(mapper.toArchive("01", issuedAt, List.of(), 72, created)).isEmpty();
        assertThat(mapper.toArchive("01", issuedAt, hours(10), 0, created)).isEmpty();
    }
}
