package com.weather.service2.component;

import com.weather.service2.config.AppProperties;
import com.weather.service2.model.ThunderRisk;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ThunderRiskRulesTest {

    private final ThunderRiskRules rules = new ThunderRiskRules(new AppProperties());

    @Test
    void muc_co_so_theo_cape() {
        assertThat(rules.evaluate(0.0, null, 0.5, 61)).isEqualTo(ThunderRisk.NONE);
        assertThat(rules.evaluate(299.0, null, 0.5, 61)).isEqualTo(ThunderRisk.NONE);
        assertThat(rules.evaluate(300.0, null, 0.5, 61)).isEqualTo(ThunderRisk.LOW);
        assertThat(rules.evaluate(999.0, null, 0.5, 61)).isEqualTo(ThunderRisk.LOW);
        assertThat(rules.evaluate(1000.0, null, 0.5, 61)).isEqualTo(ThunderRisk.MODERATE);
        assertThat(rules.evaluate(2500.0, null, 0.5, 61)).isEqualTo(ThunderRisk.HIGH);
        assertThat(rules.evaluate(3500.0, null, 0.5, 61)).isEqualTo(ThunderRisk.VERY_HIGH);
    }

    @Test
    void lifted_index_am_nang_muc_toi_da_very_high() {
        assertThat(rules.evaluate(500.0, -1.9, 0.5, 61)).isEqualTo(ThunderRisk.LOW);
        assertThat(rules.evaluate(500.0, -2.0, 0.5, 61)).isEqualTo(ThunderRisk.MODERATE);
        assertThat(rules.evaluate(500.0, -6.0, 0.5, 61)).isEqualTo(ThunderRisk.HIGH);
        assertThat(rules.evaluate(0.0, -3.0, 0.5, 61)).isEqualTo(ThunderRisk.LOW);
        assertThat(rules.evaluate(2600.0, -7.0, 0.5, 61)).isEqualTo(ThunderRisk.VERY_HIGH);
    }

    @Test
    void xac_suat_mua_thap_chi_toi_da_low() {
        assertThat(rules.evaluate(3000.0, -7.0, 0.19, 3)).isEqualTo(ThunderRisk.LOW);
        assertThat(rules.evaluate(3000.0, null, 0.2, 3)).isEqualTo(ThunderRisk.HIGH);
        assertThat(rules.evaluate(100.0, null, 0.0, 0)).isEqualTo(ThunderRisk.NONE);
    }

    @Test
    void ma_dong_95_it_nhat_high_mua_da_96_99_very_high() {
        assertThat(rules.evaluate(0.0, null, 0.1, 95)).isEqualTo(ThunderRisk.HIGH);
        assertThat(rules.evaluate(null, null, null, 95)).isEqualTo(ThunderRisk.HIGH);
        assertThat(rules.evaluate(4000.0, null, 0.9, 95)).isEqualTo(ThunderRisk.VERY_HIGH);
        assertThat(rules.evaluate(0.0, null, 0.0, 96)).isEqualTo(ThunderRisk.VERY_HIGH);
        assertThat(rules.evaluate(null, null, null, 99)).isEqualTo(ThunderRisk.VERY_HIGH);
    }

    @Test
    void thieu_cape_va_khong_phai_ma_dong_tra_null() {
        assertThat(rules.evaluate(null, -8.0, 0.9, 61)).isNull();
        assertThat(rules.evaluate(null, null, null, null)).isNull();
        assertThat(rules.evaluate(null)).isNull();
    }

    @Test
    void nguong_lay_tu_cau_hinh() {
        AppProperties props = new AppProperties();
        props.getForecast().getThunder().setCapeLow(100);
        props.getForecast().getThunder().setLowPrecipitationProbability(0.0);
        ThunderRiskRules custom = new ThunderRiskRules(props);
        assertThat(custom.evaluate(150.0, null, 0.0, 0)).isEqualTo(ThunderRisk.LOW);
    }
}
