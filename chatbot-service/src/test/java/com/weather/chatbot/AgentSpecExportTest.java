package com.weather.chatbot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.weather.chatbot.constant.AgentTools;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Xuất đặc tả agent (prompt hệ thống gốc còn "{{today}}", danh sách công cụ {@link AgentTools#DEFINITIONS}, các câu trả lời mẫu
 * khi không gọi công cụ) ra JSON cho phần fine-tune ở ai-training/chatbot, để dữ liệu huấn luyện dùng đúng prompt / công cụ của
 * chatbot đang chạy. Chỉ chạy khi có -Dchatbot.export.spec=&lt;đường dẫn file&gt;.
 */
class AgentSpecExportTest {

    @Test
    void xuat_dac_ta_agent() throws Exception {
        String target = System.getProperty("chatbot.export.spec");
        assumeTrue(target != null && !target.isBlank());

        Properties vi = new Properties();
        try (InputStream in = getClass().getResourceAsStream("/i18n/messages.properties")) {
            vi.load(new java.io.InputStreamReader(in, StandardCharsets.UTF_8));
        }
        String prompt;
        try (InputStream in = getClass().getResourceAsStream("/prompts/agent-system.md")) {
            prompt = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Map<String, Object> replies = new LinkedHashMap<>();
        for (String key : new String[]{"chat.reply.askPlace", "chat.reply.offTopic", "chat.reply.help"}) {
            replies.put(key, vi.getProperty(key));
        }
        Map<String, Object> spec = new LinkedHashMap<>();
        spec.put("systemPrompt", prompt);
        spec.put("tools", AgentTools.DEFINITIONS);
        spec.put("replies", replies);
        Path out = Path.of(target);
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        Files.writeString(out, new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT).writeValueAsString(spec),
                StandardCharsets.UTF_8);
    }
}
