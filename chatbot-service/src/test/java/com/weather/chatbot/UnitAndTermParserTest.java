package com.weather.chatbot;

import com.weather.chatbot.component.IntentFallbackParser;
import com.weather.chatbot.component.UnsupportedTerms;
import com.weather.chatbot.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Đơn vị khác đơn vị của thông số mô phỏng, câu bổ sung vào kịch bản, và khái niệm chưa có tiêu chuẩn. */
class UnitAndTermParserTest {

    private final IntentFallbackParser parser = new IntentFallbackParser();

    @Test
    void don_vi_khac_don_vi_cua_thong_so_mo_phong_thi_bi_nhan_ra() {
        assertThat(parser.foreignUnit("thêm tăng tốc độ gió 2km/h")).contains("windSpeed");
        assertThat(parser.foreignUnit("gió tăng 3 m/s ở Huế")).contains("windSpeed");
        assertThat(parser.foreignUnit("tang gio 5 km/gio")).contains("windSpeed");
        assertThat(parser.foreignUnit("tăng mưa 10mm")).contains("precipitation");
        assertThat(parser.foreignUnit("nhiệt độ tăng 10%")).contains("temperature");
        assertThat(parser.foreignUnit("giảm áp suất 2%")).contains("pressure");
    }

    @Test
    void dung_don_vi_hoac_chi_noi_thoi_luong_thi_khong_bi_chan() {
        assertThat(parser.foreignUnit("tăng tốc độ gió 30% trong 24h")).isEmpty();
        assertThat(parser.foreignUnit("Mô phỏng Hà Nội tăng 2 độ trong 48h")).isEmpty();
        assertThat(parser.foreignUnit("nhiệt độ tăng 2 độ, mưa giảm 20%")).isEmpty();
        assertThat(parser.foreignUnit("giảm áp suất 3 hPa")).isEmpty();
        assertThat(parser.foreignUnit("tăng độ ẩm 10%")).isEmpty();
    }

    @Test
    void cau_so_sanh_giua_cac_ngay() {
        assertThat(parser.dayComparison("mai có lạnh hơn nay không"))
                .contains(new IntentFallbackParser.DayComparison(IntentFallbackParser.CompareMetric.TEMPERATURE, List.of(1, 0)));
        assertThat(parser.dayComparison("ngày kia có mưa nhiều hơn mai không"))
                .contains(new IntentFallbackParser.DayComparison(IntentFallbackParser.CompareMetric.RAIN, List.of(2, 1)));
        assertThat(parser.dayComparison("mai gió có mạnh hơn không"))
                .contains(new IntentFallbackParser.DayComparison(IntentFallbackParser.CompareMetric.WIND, List.of(1, 0)));
        assertThat(parser.dayComparison("tuần này ngày nào lạnh nhất"))
                .contains(new IntentFallbackParser.DayComparison(IntentFallbackParser.CompareMetric.TEMPERATURE, List.of()));
        // So với hôm qua do service2 so (luồng riêng); không nói hai ngày hoặc không so sánh thì không phải câu này.
        assertThat(parser.dayComparison("hôm nay có nóng hơn hôm qua không")).isEmpty();
        assertThat(parser.dayComparison("hôm nay có lạnh hơn không")).isEmpty();
        assertThat(parser.dayComparison("mai có mưa không")).isEmpty();
        assertThat(parser.isComparative("mai có lạnh hơn nay không")).isTrue();
        assertThat(parser.isComparative("mai có lạnh không")).isFalse();
    }

    @Test
    void cau_bo_sung_vao_kich_ban() {
        assertThat(parser.addsToScenario("thêm tăng tốc độ gió 30%")).isTrue();
        assertThat(parser.addsToScenario("tăng mưa 10% nữa")).isTrue();
        assertThat(parser.addsToScenario("Mô phỏng Đà Nẵng tăng mưa 20%")).isFalse();
    }

    @Test
    void cum_co_van_ban_khong_bi_coi_la_khai_niem_chua_co_tieu_chuan() {
        AppProperties props = new AppProperties();
        props.getChat().setUnsupportedTerms(List.of("se lạnh", "áo ấm", "mang ô", "lạnh", "rét", "nóng"));
        props.getChat().setStandardPhrases(List.of("nắng nóng", "rét hại", "không khí lạnh"));
        UnsupportedTerms terms = new UnsupportedTerms(props);

        assertThat(terms.find("mai Hà Nội có lạnh không")).contains("lạnh");
        assertThat(terms.find("trời se lạnh chưa")).contains("se lạnh");
        assertThat(terms.find("có cần mặc áo ấm không")).contains("áo ấm");
        assertThat(terms.find("hôm nay có nóng không")).contains("nóng");
        assertThat(terms.find("có nắng nóng không")).isEmpty();
        assertThat(terms.find("có rét hại không")).isEmpty();
        assertThat(terms.find("không khí lạnh tràn về chưa")).isEmpty();
        assertThat(terms.find("thoi tiet ha noi hom nay")).isEmpty();
    }

    @Test
    void cau_so_sanh_giua_hai_noi() {
        assertThat(parser.placeComparison("Hà Nội có lạnh hơn Đà Nẵng không"))
                .containsExactly(IntentFallbackParser.CompareMetric.TEMPERATURE);
        assertThat(parser.placeComparison("Huế mưa nhiều hơn Đà Nẵng không"))
                .containsExactly(IntentFallbackParser.CompareMetric.RAIN);
        assertThat(parser.placeComparison("so sánh thời tiết Huế và Đà Nẵng"))
                .containsExactly(IntentFallbackParser.CompareMetric.values());
        // Không phải câu so sánh, hoặc so với hôm qua (luồng khác).
        assertThat(parser.placeComparison("thời tiết Huế và Đà Nẵng")).isEmpty();
        assertThat(parser.placeComparison("Hà Nội hôm qua có lạnh hơn Đà Nẵng không")).isEmpty();
        assertThat(parser.placeComparison("Hà Nội có hơn Đà Nẵng không")).isEmpty();
    }
}
