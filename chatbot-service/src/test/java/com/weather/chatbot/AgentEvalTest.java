package com.weather.chatbot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.client.impl.LlmClientImpl;
import com.weather.chatbot.component.AgentPrompt;
import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.config.HttpClientConfig;
import com.weather.chatbot.constant.AgentTools;
import com.weather.chatbot.util.TextUtils;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Đo bước chọn công cụ của agent trên agent-cases.tsv với LLM thật. Chỉ chạy khi có -Dchatbot.eval=agent và biến môi trường
 * GROQ_API_KEY (hoặc LLM_API_KEY). Chỉ gọi LLM một lượt cho mỗi câu (công cụ + tham số), không chạy công cụ. Do hạn mức token
 * của gói miễn phí nên chạy chậm (khoảng 15 phút); kết quả ghi thêm vào target/agent-eval.txt.
 */
class AgentEvalTest {

    private static final long PAUSE_MS = 9_000;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void do_chinh_xac_chon_cong_cu() throws Exception {
        String key = System.getenv("LLM_API_KEY") != null ? System.getenv("LLM_API_KEY") : System.getenv("GROQ_API_KEY");
        assumeTrue("agent".equals(System.getProperty("chatbot.eval")) && key != null && !key.isBlank());

        AppProperties props = new AppProperties();
        props.getLlm().setApiKey(key);
        props.getLlm().setCooldown(java.time.Duration.ofSeconds(15));
        LlmClient llm = new LlmClientImpl(new HttpClientConfig().llmRestClient(props), props);
        String system = new AgentPrompt(props).system("vi");

        List<String> failures = new ArrayList<>();
        int total = 0;
        int ok = 0;
        Map<String, int[]> groups = new java.util.TreeMap<>();
        List<Long> latencies = new ArrayList<>();
        for (String line : Files.readAllLines(path(System.getProperty("chatbot.eval.cases", "agent-cases.tsv")), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] c = line.split("\\|", -1);
            List<Map<String, Object>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content", system));
            if (!"-".equals(c[0])) {
                for (String turn : c[0].split("~")) {
                    messages.add(Map.of("role", turn.startsWith("a:") ? "assistant" : "user", "content", turn.substring(2)));
                }
            }
            messages.add(Map.of("role", "user", "content", c[1]));

            long started = System.currentTimeMillis();
            Optional<LlmClient.Turn> turn = ask(llm, messages);
            latencies.add(System.currentTimeMillis() - started);
            total++;
            int[] group = groups.computeIfAbsent(c.length > 4 ? c[4].trim() : "chung", k -> new int[2]);
            group[1]++;
            String verdict = turn.isEmpty() ? "KHÔNG CÓ PHẢN HỒI" : judge(turn.get(), c[2], c[3]);
            if (verdict == null) {
                ok++;
                group[0]++;
            } else {
                failures.add(String.format("%s => %s | mong đợi %s %s | nhận %s", c[1], verdict, c[2], c[3],
                        turn.map(t -> t.toolCalls().isEmpty() ? "không gọi công cụ: " + shorten(t.content())
                                : t.toolCalls().get(0).name() + " " + t.toolCalls().get(0).arguments()).orElse("-")));
            }
            Thread.sleep(PAUSE_MS);
        }

        double[] ci = wilson(ok, total);
        StringBuilder byGroup = new StringBuilder();
        groups.forEach((name, v) -> {
            double[] gci = wilson(v[0], v[1]);
            byGroup.append(String.format("  %-16s %d/%d (%.0f%%, KTC 95%% %.0f-%.0f%%)%n", name, v[0], v[1],
                    100.0 * v[0] / v[1], 100 * gci[0], 100 * gci[1]));
        });
        latencies.sort(Long::compare);
        long p95 = latencies.get(Math.min(latencies.size() - 1, (int) Math.ceil(latencies.size() * 0.95) - 1));
        String report = String.format("Agent chọn công cụ đúng %d/%d (%.0f%%), khoảng tin cậy 95%% (Wilson) %.0f-%.0f%%%n"
                        + "Độ trễ một lượt chọn công cụ: trung vị %d ms, p95 %d ms%nTheo nhóm:%n%s%n%s", ok, total,
                100.0 * ok / total, 100 * ci[0], 100 * ci[1], latencies.get(latencies.size() / 2), p95, byGroup,
                String.join("\n", failures));
        System.out.println(report);
        Files.writeString(Path.of("target", "agent-eval-" + System.getProperty("chatbot.eval.cases", "agent-cases.tsv") + ".txt"),
                report, StandardCharsets.UTF_8);
        assertThat(100.0 * ok / total).isGreaterThanOrEqualTo(80.0);
    }

    /** Khoảng tin cậy Wilson 95% cho tỉ lệ ok/total. */
    static double[] wilson(int ok, int total) {
        if (total == 0) {
            return new double[]{0, 0};
        }
        double z = 1.96;
        double p = (double) ok / total;
        double denom = 1 + z * z / total;
        double center = (p + z * z / (2 * total)) / denom;
        double margin = z * Math.sqrt(p * (1 - p) / total + z * z / (4.0 * total * total)) / denom;
        return new double[]{Math.max(0, center - margin), Math.min(1, center + margin)};
    }

    private Optional<LlmClient.Turn> ask(LlmClient llm, List<Map<String, Object>> messages) throws InterruptedException {
        for (int attempt = 0; attempt < 4; attempt++) {
            while (!llm.available()) {
                Thread.sleep(2_000);
            }
            Optional<LlmClient.Turn> turn = llm.chat(messages, AgentTools.DEFINITIONS);
            if (turn.isPresent()) {
                return turn;
            }
            Thread.sleep(PAUSE_MS);
        }
        return Optional.empty();
    }

    /** null = đạt; ngược lại là lý do sai. */
    private String judge(LlmClient.Turn turn, String expectedTool, String expectedArgs) throws IOException {
        if ("NONE".equals(expectedTool)) {
            return turn.toolCalls().isEmpty() ? null : "đáng lẽ không gọi công cụ";
        }
        if (turn.toolCalls().isEmpty()) {
            return "không gọi công cụ";
        }
        LlmClient.ToolCall call = turn.toolCalls().get(0);
        if (!expectedTool.equals(call.name())) {
            return "sai công cụ";
        }
        JsonNode args = objectMapper.readTree(call.arguments());
        List<String> expectedKeys = new ArrayList<>();
        for (String pair : expectedArgs.split(";")) {
            if (pair.isBlank()) {
                continue;
            }
            String[] kv = pair.split("=", 2);
            expectedKeys.add(kv[0]);
            JsonNode actual = args.path(kv[0]);
            if (actual.isMissingNode() || actual.isNull()) {
                return "thiếu tham số " + kv[0];
            }
            if (!matches(kv[0], kv[1], actual)) {
                return "sai tham số " + kv[0];
            }
        }
        if (AgentTools.PROPOSE_SIMULATION.equals(expectedTool)) {
            for (String param : AgentTools.SIMULATION_PARAMS.keySet()) {
                if (!expectedKeys.contains(param) && args.path(param).isNumber() && args.path(param).asDouble() != 0) {
                    return "tự thêm thông số " + param;
                }
            }
            if (!expectedKeys.contains("hours") && args.path("hours").isNumber() && args.path("hours").asInt() != 24) {
                return "tự thêm số giờ";
            }
        }
        return null;
    }

    private boolean matches(String key, String expected, JsonNode actual) {
        if ("place".equals(key)) {
            String got = TextUtils.words(actual.asText());
            for (String alt : expected.split("/")) {
                String want = TextUtils.words(alt);
                if (got.equals(want) || got.contains(want) || want.contains(got)) {
                    return true;
                }
            }
            return false;
        }
        if (actual.isNumber()) {
            return Math.abs(actual.asDouble() - Double.parseDouble(expected)) < 1e-6;
        }
        return expected.equals(actual.asText());
    }

    private static String shorten(String text) {
        String t = text == null ? "" : text.replace('\n', ' ');
        return t.length() > 80 ? t.substring(0, 80) + "..." : t;
    }

    private static Path path(String name) throws IOException {
        try {
            return Path.of(AgentEvalTest.class.getResource("/" + name).toURI());
        } catch (Exception ex) {
            throw new IOException(ex);
        }
    }
}
