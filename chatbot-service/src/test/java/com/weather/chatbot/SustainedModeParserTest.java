package com.weather.chatbot;

import com.weather.chatbot.component.IntentFallbackParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Nhận câu muốn duy trì thay đổi suốt thời gian mô phỏng (SUSTAINED); "suốt" chỉ để nói thời lượng thì không tính. */
class SustainedModeParserTest {

    private final IntentFallbackParser parser = new IntentFallbackParser();

    @Test
    void noi_ro_duy_tri_thi_la_sustained() {
        assertThat(parser.asksSustained("mô phỏng Hà Nội tăng 2 độ, duy trì suốt 48 giờ")).isTrue();
        assertThat(parser.asksSustained("tăng mưa 20% liên tục ở Huế")).isTrue();
        assertThat(parser.asksSustained("giữ nguyên mức tăng 2 độ suốt thời gian mô phỏng")).isTrue();
        assertThat(parser.asksSustained("keep +2 degrees throughout the run")).isTrue();
    }

    @Test
    void suot_chi_noi_thoi_luong_hoac_khong_noi_thi_ap_mot_lan() {
        assertThat(parser.asksSustained("mô phỏng Hà Nội tăng 2 độ trong suốt 48 giờ")).isFalse();
        assertThat(parser.asksSustained("mô phỏng Đà Nẵng giảm mưa 30% trong 72 giờ")).isFalse();
    }
}
