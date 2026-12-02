package com.weather.chatbot.component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.constant.AnswerPrompt;
import com.weather.chatbot.util.TextUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Nhờ LLM ngoài viết câu trả lời từ câu hỏi + bảng số liệu thật. Mọi con số trong câu trả lời phải có trong bảng
 * (hoặc trong câu hỏi); sai, trống, quá dài hoặc LLM không dùng được thì trả lại câu mẫu của code.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnswerWriter {

    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)?");
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final LlmClient llm;
    private final AppProperties props;
    private final ObjectMapper objectMapper;

    /** byLlm = true nếu câu trả lời do LLM viết và đã qua kiểm tra. */
    public record Written(String text, boolean byLlm) {
    }

    /**
     * @param facts bảng số liệu (khóa tiếng Việt, giá trị đã chuẩn hóa đơn vị)
     * @param hint  ghi chú thêm cho từng loại câu hỏi (có thể null)
     */
    public Written write(String question, Map<String, Object> facts, String fallback, String locale, String hint) {
        if (!llm.available()) {
            return new Written(fallback, false);
        }
        try {
            Map<String, Object> sheet = new LinkedHashMap<>();
            sheet.put("ngày hôm nay", LocalDate.now(ZONE).format(DATE));
            sheet.putAll(facts);
            String json = objectMapper.writeValueAsString(sheet);
            String user = "Câu hỏi: " + question + "\n\nBẢNG SỐ LIỆU (JSON):\n" + json
                    + (hint == null ? "" : "\n\nGhi chú: " + hint);
            Optional<String> out = llm.complete(AnswerPrompt.system(locale), user);
            if (out.isPresent() && acceptable(out.get(), question + " " + json)) {
                return new Written(out.get().trim(), true);
            }
            out.ifPresent(o -> log.warn("Bỏ câu trả lời của LLM (số liệu lạ hoặc sai định dạng): {}", o));
        } catch (Exception ex) {
            log.warn("Không dựng được câu trả lời bằng LLM: {}", ex.getMessage());
        }
        return new Written(fallback, false);
    }

    /** Câu hợp lệ: không trống, không quá dài, không phải JSON / mã, và mọi số đều có trong nguồn. */
    boolean acceptable(String answer, String allowedText) {
        String text = answer == null ? "" : answer.trim();
        return !text.isEmpty() && text.length() <= props.getLlm().getMaxAnswerChars()
                && !text.contains("```") && !text.startsWith("{") && !opinionated(text) && supported(text, allowedText);
    }

    /**
     * Cụm từ của nhận xét / lời khuyên chủ quan (trang phục, mang ô, "nóng / lạnh / oi / dễ chịu"...). Hệ thống chưa có tiêu
     * chuẩn cho những điều này (docs/tieu-chuan-khi-tuong.md) nên câu trả lời chứa chúng bị loại, dù đã dặn trong prompt.
     */
    private static final List<String> OPINION_PHRASES = List.of(
            "không cần mặc", "cần mặc", "nên mặc", "nên mang", "nên đem", "mang theo ô", "mang ô", "áo ấm", "áo khoác", "bạn nên",
            "nên hạn chế", "nên tránh", "nên ở trong nhà", "khuyên bạn", "khuyến cáo bạn", "dễ chịu", "oi bức", "oi nồng", "se lạnh",
            "mát mẻ", "nóng bức", "khá nóng", "rất nóng", "hơi nóng", "khá lạnh", "rất lạnh", "hơi lạnh", "thoải mái");

    /** Khẳng định "không có dữ liệu": chỉ được nói khi công cụ đã trả như vậy, không phải khi model chưa hề tra. */
    private static final List<String> NO_DATA_PHRASES = List.of(
            "chưa có dữ liệu", "không có dữ liệu", "chưa có số liệu", "không có số liệu", "chưa có thông tin về");

    public static boolean opinionated(String text) {
        String s = " " + TextUtils.accentedWords(text) + " ";
        return OPINION_PHRASES.stream().anyMatch(p -> s.contains(" " + p + " ") || s.contains(" " + p));
    }

    public static boolean claimsNoData(String text) {
        String s = TextUtils.accentedWords(text);
        return NO_DATA_PHRASES.stream().anyMatch(s::contains);
    }

    /** Số trong câu trả lời phải có trong nguồn, cho phép làm tròn (23,6 -> 23 hoặc 24). */
    static boolean supported(String answer, String allowedText) {
        List<Double> allowed = numbers(allowedText);
        Matcher m = NUMBER.matcher(answer);
        while (m.find()) {
            boolean ok = false;
            for (double n : candidates(m.group())) {
                for (double f : allowed) {
                    if (Math.abs(f - n) < 1e-9
                            || (n == Math.rint(n) && (Math.round(f) == (long) n || Math.floor(f) == n))
                            || Math.abs(Math.round(f * 10) / 10.0 - n) < 1e-9) {
                        ok = true;
                        break;
                    }
                }
            }
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    /** "23,6" -> 23.6; "2.162" có thể là 2,162 hoặc 2162 (dấu chấm hàng nghìn kiểu Việt Nam). */
    private static List<Double> candidates(String token) {
        List<Double> out = new ArrayList<>();
        out.add(Double.parseDouble(token.replace(',', '.')));
        if (token.matches("\\d{1,3}(\\.\\d{3})+")) {
            out.add(Double.parseDouble(token.replace(".", "")));
        }
        return out;
    }

    private static List<Double> numbers(String text) {
        List<Double> out = new ArrayList<>();
        Matcher m = NUMBER.matcher(text);
        while (m.find()) {
            out.add(Double.parseDouble(m.group().replace(',', '.')));
        }
        return out;
    }
}
