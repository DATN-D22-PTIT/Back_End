package com.weather.chatbot.component;

import com.weather.chatbot.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Prompt hệ thống của agent. Mặc định đọc prompts/agent-system.md trong jar; đặt app.chat.agent.prompt-file để dùng file
 * ngoài (đọc lại mỗi lượt nên sửa là có hiệu lực ngay, không cần build).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentPrompt {

    private static final String RESOURCE = "prompts/agent-system.md";
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEEE, dd/MM/yyyy", Locale.forLanguageTag("vi"));

    private final AppProperties props;

    private volatile String bundled;

    public String system(String locale) {
        String text = load().replace("{{today}}", LocalDate.now(ZONE).format(DATE));
        return "en".equalsIgnoreCase(locale)
                ? text + "\n\nTrả lời toàn bộ bằng tiếng Anh (khóa trong số liệu là tiếng Việt, hãy dịch).\n"
                : text;
    }

    private String load() {
        String file = props.getChat().getAgent().getPromptFile();
        if (file != null && !file.isBlank()) {
            try {
                return Files.readString(Path.of(file), StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException ex) {
                log.warn("Không đọc được prompt-file '{}', dùng prompt trong jar: {}", file, ex.getMessage());
            }
        }
        String cached = bundled;
        if (cached == null) {
            try {
                cached = new String(new ClassPathResource(RESOURCE).getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                throw new IllegalStateException("Thiếu " + RESOURCE, ex);
            }
            bundled = cached;
        }
        return cached;
    }
}
