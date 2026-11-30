package com.weather.chatbot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.component.AnswerWriter;
import com.weather.chatbot.config.AppProperties;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Bước kiểm tra câu trả lời của LLM: số liệu phải có trong bảng, sai thì dùng câu mẫu. */
class AnswerWriterTest {

    private static final Map<String, Object> FACTS = Map.of("nhiệt độ °C", 23.6, "độ ẩm %", 64, "ngày", "01/12");
    private static final String FALLBACK = "câu mẫu";

    private final LlmClient llm = mock(LlmClient.class);
    private final AnswerWriter writer = new AnswerWriter(llm, new AppProperties(), new ObjectMapper());

    private AnswerWriter.Written ask(String llmAnswer) {
        when(llm.available()).thenReturn(true);
        when(llm.complete(anyString(), anyString())).thenReturn(Optional.ofNullable(llmAnswer));
        return writer.write("Hà Nội bao nhiêu độ?", FACTS, FALLBACK, "vi", null);
    }

    @Test
    void dung_cau_cua_llm_khi_so_lieu_khop_ke_ca_lam_tron() {
        assertThat(ask("Hà Nội đang 23,6 độ, độ ẩm 64%.").byLlm()).isTrue();
        assertThat(ask("Khoảng 24 độ, ngày 1/12.").byLlm()).isTrue();
        assertThat(ask("Hà Nội đang 23,6 độ, độ ẩm 64%.").text()).isEqualTo("Hà Nội đang 23,6 độ, độ ẩm 64%.");
    }

    @Test
    void chap_nhan_so_co_dau_cham_hang_nghin() {
        when(llm.available()).thenReturn(true);
        when(llm.complete(anyString(), anyString())).thenReturn(Optional.of("Lưu lượng khoảng 2.162 m³/s."));
        assertThat(writer.write("lũ thế nào", Map.of("lưu lượng m³/s", 2161.72), FALLBACK, "vi", null).byLlm()).isTrue();
    }

    @Test
    void bo_cau_co_so_la_hoac_sai_dinh_dang_va_dung_cau_mau() {
        assertThat(ask("Hà Nội đang 31 độ.")).isEqualTo(new AnswerWriter.Written(FALLBACK, false));
        assertThat(ask("Độ ẩm 64% và gió cấp 3.").byLlm()).isFalse();
        assertThat(ask("   ").byLlm()).isFalse();
        assertThat(ask("```json {} ```").byLlm()).isFalse();
        assertThat(ask("{\"a\":1}").byLlm()).isFalse();
        assertThat(ask("x".repeat(2000)).byLlm()).isFalse();
        assertThat(ask(null).text()).isEqualTo(FALLBACK);
    }

    @Test
    void khong_goi_llm_khi_chua_san_sang() {
        when(llm.available()).thenReturn(false);
        AnswerWriter.Written written = writer.write("Hà Nội bao nhiêu độ?", FACTS, FALLBACK, "vi", null);
        assertThat(written).isEqualTo(new AnswerWriter.Written(FALLBACK, false));
        verify(llm, never()).complete(anyString(), anyString());
    }
}
