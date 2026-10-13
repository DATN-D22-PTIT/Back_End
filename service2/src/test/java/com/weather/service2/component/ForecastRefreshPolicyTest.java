package com.weather.service2.component;

import com.weather.service2.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class ForecastRefreshPolicyTest {

    private final ForecastRefreshPolicy policy = new ForecastRefreshPolicy(new AppProperties());

    @Test
    void tinh_ma_2_so_dung_cua_so_tinh() {
        assertThat(policy.isProvince("01")).isTrue();
        assertThat(policy.refreshWindow("01")).isEqualTo(Duration.ofMinutes(180));
        assertThat(policy.staleAfter("01")).isEqualTo(Duration.ofMinutes(270));
    }

    @Test
    void xa_ma_5_so_dung_cua_so_xa() {
        assertThat(policy.isProvince("00004")).isFalse();
        assertThat(policy.refreshWindow("00004")).isEqualTo(Duration.ofMinutes(360));
        assertThat(policy.staleAfter("00004")).isEqualTo(Duration.ofMinutes(420));
    }

    @Test
    void stale_after_mac_dinh_lon_hon_cua_so_lam_moi() {
        assertThat(policy.staleAfter("01")).isGreaterThan(policy.refreshWindow("01"));
        assertThat(policy.staleAfter("00004")).isGreaterThan(policy.refreshWindow("00004"));
    }

    @Test
    void cua_so_lay_tu_cau_hinh() {
        AppProperties props = new AppProperties();
        props.getForecast().setRefreshWindow(Duration.ofMinutes(5));
        props.getForecast().setCommuneRefreshWindow(Duration.ofMinutes(7));
        ForecastRefreshPolicy custom = new ForecastRefreshPolicy(props);
        assertThat(custom.refreshWindow("79")).isEqualTo(Duration.ofMinutes(5));
        assertThat(custom.refreshWindow("26734")).isEqualTo(Duration.ofMinutes(7));
    }
}
