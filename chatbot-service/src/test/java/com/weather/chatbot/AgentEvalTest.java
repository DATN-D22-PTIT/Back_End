package com.weather.chatbot;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.LlmClient;
import com.weather.chatbot.client.OllamaClient;
import com.weather.chatbot.client.impl.LlmClientImpl;
import com.weather.chatbot.client.impl.OllamaClientImpl;
import com.weather.chatbot.component.AgentPrompt;
import com.weather.chatbot.component.SimulationProposer;
import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.config.HttpClientConfig;
import com.weather.chatbot.constant.AgentTools;
import com.weather.chatbot.util.TextUtils;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Đo bước chọn công cụ của agent trên một bộ câu (-Dchatbot.eval.cases, mặc định agent-cases.tsv) với model thật:
 * <ul>
 *   <li>-Dchatbot.eval=agent: LLM ngoài (Groq), cần biến môi trường GROQ_API_KEY (hoặc LLM_API_KEY);</li>
 *   <li>-Dchatbot.eval=local-agent: model trên Ollama (localhost:11434), mặc định agent fine-tune
 *       (app.chat.agent.local-model); -Dchatbot.eval.model=qwen2.5:3b để đo model gốc. Kết quả ghi riêng theo tên model.</li>
 * </ul>
 * Cùng prompt hệ thống, cùng công cụ, cùng cách chấm. Mỗi câu gọi model một lượt (công cụ + tham số), không chạy công cụ.
 * <p>Chạy được nhiều lần: kết quả từng câu ghi ngay vào eval-results/agent-eval-&lt;bộ câu&gt;.progress.tsv (ngoài target/ nên
 * mvn clean không xóa); lần sau bỏ qua câu đã có kết quả OK / FAIL, chỉ đo câu còn thiếu. Câu không gọi được LLM (HTTP 429, mạng)
 * ghi ERROR, không tính vào độ chính xác và được đo lại lần sau. Lỗi liên tiếp {@value #MAX_CONSECUTIVE_ERRORS} câu (thường do hết
 * hạn mức ngày) thì dừng. -Dchatbot.eval.restart=true xóa tiến độ để đo lại từ đầu. Báo cáo (kể cả khi chưa xong) ghi vào
 * eval-results/agent-eval-&lt;bộ câu&gt;.txt; ngưỡng 80% chỉ kiểm khi đã đo đủ mọi câu.
 */
class AgentEvalTest {

    private static final long PAUSE_MS = 9_000;
    private static final int MAX_ATTEMPTS = 4;
    private static final int MAX_CONSECUTIVE_ERRORS = 3;
    private static final Path RESULTS_DIR = Path.of("eval-results");

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Kết quả một câu: status OK | FAIL | ERROR. */
    private record Outcome(String key, String status, String group, long latencyMs, String question, String detail) {

        String toLine() {
            return String.join("\t", clean(key), status, clean(group), String.valueOf(latencyMs), clean(question), clean(detail));
        }

        static Outcome parse(String line) {
            String[] f = line.split("\t", -1);
            return f.length < 6 ? null : new Outcome(f[0], f[1], f[2], Long.parseLong(f[3]), f[4], f[5]);
        }
    }

    /** Một lượt chọn công cụ: LLM ngoài (agent chính) hoặc model trên Ollama (agent cục bộ / model gốc để so sánh). */
    private interface Chooser {
        Optional<LlmClient.Turn> choose(List<Map<String, Object>> messages) throws InterruptedException;
    }

    @Test
    void do_chinh_xac_chon_cong_cu() throws Exception {
        String mode = System.getProperty("chatbot.eval");
        AppProperties props = new AppProperties();
        Chooser chooser;
        String prefix;
        long pauseMs;
        if ("local-agent".equals(mode)) {
            // Model trên Ollama (mặc định agent fine-tune; -Dchatbot.eval.model=qwen2.5:3b để đo model gốc). Không tốn hạn mức.
            String model = System.getProperty("chatbot.eval.model", props.getChat().getAgent().getLocalModel());
            props.getOllama().setReadTimeout(java.time.Duration.ofSeconds(120));
            OllamaClient ollama = new OllamaClientImpl(new HttpClientConfig().ollamaRestClient(props), props, objectMapper);
            assumeTrue(ollama.isAvailable());
            chooser = messages -> ollama.chatTools(model, messages, AgentTools.DEFINITIONS);
            prefix = "agent-eval-" + model.replace(':', '_') + "-";
            pauseMs = 0;
        } else {
            String key = System.getenv("LLM_API_KEY") != null ? System.getenv("LLM_API_KEY") : System.getenv("GROQ_API_KEY");
            assumeTrue("agent".equals(mode) && key != null && !key.isBlank());
            props.getLlm().setApiKey(key);
            props.getLlm().setCooldown(java.time.Duration.ofSeconds(15));
            LlmClient llm = new LlmClientImpl(new HttpClientConfig().llmRestClient(props), props);
            chooser = messages -> ask(llm, messages);
            prefix = "agent-eval-";
            pauseMs = PAUSE_MS;
        }
        String system = new AgentPrompt(props).system("vi");

        String casesName = System.getProperty("chatbot.eval.cases", "agent-cases.tsv");
        Files.createDirectories(RESULTS_DIR);
        Path progress = RESULTS_DIR.resolve(prefix + casesName + ".progress.tsv");
        if (Boolean.getBoolean("chatbot.eval.restart")) {
            Files.deleteIfExists(progress);
        }
        Map<String, Outcome> done = new LinkedHashMap<>();
        if (Files.exists(progress)) {
            for (String line : Files.readAllLines(progress, StandardCharsets.UTF_8)) {
                Outcome o = Outcome.parse(line);
                if (o != null && !"ERROR".equals(o.status())) {
                    done.put(o.key(), o);
                }
            }
        }

        List<String[]> cases = new ArrayList<>();
        for (String line : Files.readAllLines(path(casesName), StandardCharsets.UTF_8)) {
            if (!line.isBlank() && !line.startsWith("#")) {
                cases.add(line.split("\\|", -1));
            }
        }

        int consecutiveErrors = 0;
        boolean stopped = false;
        for (String[] c : cases) {
            String caseKey = caseKey(c);
            if (done.containsKey(caseKey)) {
                continue;
            }
            List<Map<String, Object>> messages = new ArrayList<>();
            messages.add(Map.of("role", "system", "content", system));
            if (!"-".equals(c[0])) {
                for (String turn : c[0].split("~")) {
                    messages.add(Map.of("role", turn.startsWith("a:") ? "assistant" : "user",
                            "content", turn.substring(2).replace("\\n", "\n")));
                }
            }
            messages.add(Map.of("role", "user", "content", c[1]));

            long started = System.currentTimeMillis();
            Optional<LlmClient.Turn> turn = chooser.choose(messages);
            long latency = System.currentTimeMillis() - started;
            String group = c.length > 4 ? c[4].trim() : "chung";
            Outcome outcome;
            if (turn.isEmpty()) {
                consecutiveErrors++;
                outcome = new Outcome(caseKey, "ERROR", group, latency, c[1], "không gọi được model (hạn mức / mạng / Ollama)");
            } else {
                consecutiveErrors = 0;
                String verdict = judge(turn.get(), c[2], c[3]);
                outcome = new Outcome(caseKey, verdict == null ? "OK" : "FAIL", group, latency, c[1], verdict == null ? ""
                        : String.format("%s | mong đợi %s %s | nhận %s", verdict, c[2], c[3], received(turn.get())));
                done.put(caseKey, outcome);
            }
            Files.writeString(progress, outcome.toLine() + "\n", StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                stopped = true;
                break;
            }
            Thread.sleep(pauseMs);
        }

        List<Outcome> measured = cases.stream().map(c -> done.get(caseKey(c))).filter(java.util.Objects::nonNull).toList();
        int remaining = cases.size() - measured.size();
        String report = report(prefix + casesName, measured, remaining, stopped);
        System.out.println(report);
        Files.writeString(RESULTS_DIR.resolve(prefix + casesName + ".txt"), report, StandardCharsets.UTF_8);
        if (remaining == 0) {
            long ok = measured.stream().filter(o -> "OK".equals(o.status())).count();
            assertThat(100.0 * ok / measured.size()).isGreaterThanOrEqualTo(80.0);
        }
    }

    private static String report(String casesName, List<Outcome> measured, int remaining, boolean stopped) {
        StringBuilder sb = new StringBuilder();
        sb.append("Bộ câu: ").append(casesName).append('\n');
        if (remaining > 0) {
            sb.append(String.format("CHƯA XONG: còn %d câu chưa đo%s. Chạy lại cùng lệnh để đo tiếp.%n", remaining,
                    stopped ? " (dừng vì lỗi API liên tiếp, có thể hết hạn mức ngày)" : ""));
        }
        if (measured.isEmpty()) {
            return sb.toString();
        }
        int ok = (int) measured.stream().filter(o -> "OK".equals(o.status())).count();
        int total = measured.size();
        double[] ci = wilson(ok, total);
        sb.append(String.format("Agent chọn công cụ đúng %d/%d (%.0f%%), khoảng tin cậy 95%% (Wilson) %.0f-%.0f%%%n", ok, total,
                100.0 * ok / total, 100 * ci[0], 100 * ci[1]));
        List<Long> latencies = measured.stream().map(Outcome::latencyMs).sorted().toList();
        long p95 = latencies.get(Math.min(latencies.size() - 1, (int) Math.ceil(latencies.size() * 0.95) - 1));
        sb.append(String.format("Độ trễ một lượt chọn công cụ (gồm thời gian chờ khi bị giới hạn tốc độ): trung vị %d ms, p95 %d ms%n",
                latencies.get(latencies.size() / 2), p95));
        sb.append("Theo nhóm:\n");
        Map<String, int[]> groups = new TreeMap<>();
        for (Outcome o : measured) {
            int[] g = groups.computeIfAbsent(o.group(), k -> new int[2]);
            g[1]++;
            if ("OK".equals(o.status())) {
                g[0]++;
            }
        }
        groups.forEach((name, v) -> {
            double[] gci = wilson(v[0], v[1]);
            sb.append(String.format("  %-16s %d/%d (%.0f%%, KTC 95%% %.0f-%.0f%%)%n", name, v[0], v[1], 100.0 * v[0] / v[1],
                    100 * gci[0], 100 * gci[1]));
        });
        sb.append('\n');
        measured.stream().filter(o -> "FAIL".equals(o.status()))
                .forEach(o -> sb.append(o.key()).append(" | ").append(o.question()).append(" => ").append(o.detail()).append('\n'));
        return sb.toString();
    }

    /** Khóa của một câu: cột id (cột 6) nếu có, ngược lại lịch sử + câu hỏi. */
    private static String caseKey(String[] c) {
        return c.length > 5 && !c[5].isBlank() ? c[5].trim() : c[0] + " / " + c[1];
    }

    private static String received(LlmClient.Turn t) {
        return t.toolCalls().isEmpty() ? "không gọi công cụ: " + shorten(t.content())
                : t.toolCalls().get(0).name() + " " + t.toolCalls().get(0).arguments();
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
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

    /** Gọi LLM; khi đang bị giới hạn tốc độ (LlmClient tạm dừng theo retry-after) thì chờ rồi thử lại, tối đa MAX_ATTEMPTS lần. */
    private Optional<LlmClient.Turn> ask(LlmClient llm, List<Map<String, Object>> messages) throws InterruptedException {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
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
                // Bỏ trống số giờ = mặc định của hệ thống (SimulationProposer.DEFAULT_HOURS): kết quả như ghi rõ.
                if ("hours".equals(kv[0]) && AgentTools.PROPOSE_SIMULATION.equals(expectedTool)
                        && Integer.parseInt(kv[1]) == SimulationProposer.DEFAULT_HOURS) {
                    continue;
                }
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
            if (!expectedKeys.contains("sustained") && args.path("sustained").asBoolean(false)) {
                return "tự bật chế độ duy trì";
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
