package com.weather.chatbot.component;

import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.util.TextUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Khái niệm thời tiết người dùng hay hỏi nhưng hệ thống chưa có văn bản / tiêu chuẩn chính thức để kết luận (nồm, oi, dễ chịu...;
 * danh sách ở app.chat.unsupported-terms, lấy từ các mục "chưa có nguồn" của docs/tieu-chuan-khi-tuong.md). Luồng dự phòng dùng
 * để nói rõ là không kết luận, chỉ nêu số liệu. Khi tìm được văn bản gốc cho một khái niệm thì bỏ nó khỏi danh sách và thêm tiêu
 * chuẩn vào {@link MeteoStandards}.
 */
@Component
@RequiredArgsConstructor
public class UnsupportedTerms {

    private final AppProperties props;

    /**
     * Khái niệm đầu tiên trong câu hỏi (theo thứ tự cấu hình, so khớp có dấu theo ranh giới từ). Câu gõ không dấu chỉ khớp khái
     * niệm từ hai chữ trở lên (một chữ không dấu như "oi" trùng quá nhiều từ khác).
     */
    public Optional<String> find(String message) {
        String accented = " " + TextUtils.accentedWords(message) + " ";
        boolean plain = !TextUtils.hasDiacritics(message);
        String words = " " + TextUtils.words(message) + " ";
        // Cụm đã có văn bản / là tên hiện tượng ("nắng nóng", "rét hại", "không khí lạnh") chứa từ trong danh sách nhưng không
        // phải nhận xét chủ quan: bỏ trước khi so.
        for (String phrase : props.getChat().getStandardPhrases()) {
            accented = accented.replace(" " + TextUtils.accentedWords(phrase) + " ", "  ");
            words = words.replace(" " + TextUtils.words(phrase) + " ", "  ");
        }
        for (String term : props.getChat().getUnsupportedTerms()) {
            String t = TextUtils.accentedWords(term);
            if (t.isEmpty()) {
                continue;
            }
            if (accented.contains(" " + t + " ")) {
                return Optional.of(term);
            }
            String unaccented = TextUtils.words(term);
            if (plain && unaccented.contains(" ") && words.contains(" " + unaccented + " ")) {
                return Optional.of(term);
            }
        }
        return Optional.empty();
    }
}
