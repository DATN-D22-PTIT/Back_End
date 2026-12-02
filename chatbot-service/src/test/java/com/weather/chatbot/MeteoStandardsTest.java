package com.weather.chatbot;

import com.weather.chatbot.component.MeteoStandards;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Các ngưỡng phải đúng từng chữ của văn bản gốc (docs/tieu-chuan-khi-tuong.md): biên trên / dưới đều được kiểm tra. */
class MeteoStandardsTest {

    private final MeteoStandards standards = new MeteoStandards();

    private List<String> keys(Double tmax, Double tmean, Double rain) {
        return standards.thresholds(tmax, tmean, rain).stream().map(MeteoStandards.Finding::key).toList();
    }

    @Test
    void nang_nong_la_nhiet_do_cao_nhat_vuot_qua_35_do() {
        assertThat(keys(35.0, null, null)).isEmpty();      // "vượt quá 35°C" nên đúng 35 chưa đạt
        assertThat(keys(35.1, null, null)).containsExactly("chat.std.heat");
        assertThat(keys(null, null, null)).isEmpty();
    }

    @Test
    void ret_hai_la_nhiet_do_trung_binh_ngay_duoi_13_do() {
        assertThat(keys(null, 13.0, null)).isEmpty();      // "xuống dưới 13°C"
        assertThat(keys(null, 12.9, null)).containsExactly("chat.std.coldSpell");
    }

    @Test
    void mua_to_tren_50_den_100_mua_rat_to_tren_100_mm_24_gio() {
        assertThat(keys(null, null, 50.0)).isEmpty();
        assertThat(keys(null, null, 50.1)).containsExactly("chat.std.rain.heavy");
        assertThat(keys(null, null, 100.0)).containsExactly("chat.std.rain.heavy");
        assertThat(keys(null, null, 100.1)).containsExactly("chat.std.rain.veryHeavy");
    }

    @Test
    void chi_so_uv_theo_who_lam_tron_so_nguyen_va_nguong_3_va_8() {
        assertThat(standards.indices(2.4, null).get(0).key()).isEqualTo("chat.std.uv.below");   // làm tròn 2
        assertThat(standards.indices(2.6, null).get(0).args()).containsExactly(3L, "Moderate"); // làm tròn 3
        assertThat(standards.indices(5.4, null).get(0).args()).containsExactly(5L, "Moderate");
        assertThat(standards.indices(6.0, null).get(0).args()).containsExactly(6L, "High");
        assertThat(standards.indices(7.4, null).get(0).args()).containsExactly(7L, "High");
        assertThat(standards.indices(8.0, null).get(0).args()).containsExactly(8L, "Very high");
        assertThat(standards.indices(8.0, null).get(0).key()).isEqualTo("chat.std.uv.strong");
        assertThat(standards.indices(10.4, null).get(0).args()).containsExactly(10L, "Very high");
        assertThat(standards.indices(11.0, null).get(0).args()).containsExactly(11L, "Extreme");
    }

    @Test
    void cap_beaufort_tra_theo_bang_hai_ly_gio_cua_met_office() {
        assertThat(standards.beaufort(0.4)).isEqualTo(1);    // 0,78 làm tròn 1 hải lý/giờ: 1-3 là cấp 1
        assertThat(standards.beaufort(0.2)).isEqualTo(0);    // 0,4 làm tròn 0 -> cấp 0
        assertThat(standards.beaufort(5.1)).isEqualTo(3);    // 9,9 -> 10 hải lý/giờ: 7-10 là cấp 3
        assertThat(standards.beaufort(5.4)).isEqualTo(3);    // 10,50 -> 10: 7-10 là cấp 3
        assertThat(standards.beaufort(5.5)).isEqualTo(4);    // 10,69 -> 11: 11-16 là cấp 4
        assertThat(standards.beaufort(12.0)).isEqualTo(6);   // 23,3 -> 23: 22-27 là cấp 6
        assertThat(standards.beaufort(33.0)).isEqualTo(12);  // 64,2 -> 64: từ 64 là cấp 12
    }
}
