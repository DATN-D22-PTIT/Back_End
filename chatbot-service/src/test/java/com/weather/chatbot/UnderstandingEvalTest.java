package com.weather.chatbot;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.chatbot.client.OllamaClient;
import com.weather.chatbot.client.impl.OllamaClientImpl;
import com.weather.chatbot.component.IntentFallbackParser;
import com.weather.chatbot.component.ProvinceGazetteer;
import com.weather.chatbot.component.QueryUnderstanding;
import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.config.HttpClientConfig;
import com.weather.chatbot.constant.IntentTypes;
import com.weather.chatbot.model.AdministrativeProvince;
import com.weather.chatbot.repository.AdministrativeProvinceRepository;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Đo độ đúng phần hiểu câu hỏi trên understanding-cases.tsv. Mặc định chạy không có LLM (chỉ luật);
 * thêm -Dchatbot.eval=ollama để đo cùng Ollama thật (model đặt bằng -Dchatbot.eval.model).
 */
class UnderstandingEvalTest {

    private static final Map<String, String> LABELS = Map.of(
            IntentTypes.WEATHER_FORECAST_HOURLY, "WEATHER", IntentTypes.AIR_QUALITY, "AIR",
            IntentTypes.ADVISORIES, "ADVISORIES", IntentTypes.STORMS, "STORMS", IntentTypes.FLOODS, "FLOODS",
            IntentTypes.SIMULATION_PROPOSE, "SIMULATE", IntentTypes.SIMULATION_EXPLAIN, "EXPLAIN",
            IntentTypes.GENERAL_HELP, "OTHER");

    private static final Map<String, IntentFallbackParser.TimeScope> TIMES = Map.of(
            "TODAY", IntentFallbackParser.TimeScope.TODAY, "TOMORROW", IntentFallbackParser.TimeScope.TOMORROW,
            "AFTER", IntentFallbackParser.TimeScope.DAY_AFTER_TOMORROW,
            "MULTI", IntentFallbackParser.TimeScope.MULTI_DAY);

    @Test
    void do_do_chinh_xac() throws IOException {
        boolean useOllama = "ollama".equals(System.getProperty("chatbot.eval"));
        QueryUnderstanding understanding = new QueryUnderstanding(new IntentFallbackParser(), gazetteer(),
                useOllama ? ollama() : mock(OllamaClient.class), new ObjectMapper());

        Map<String, int[]> score = new LinkedHashMap<>();
        List<String> failures = new ArrayList<>();
        for (String line : resource("/understanding-cases.tsv")) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] c = line.split("\\|");
            String previous = LABELS.entrySet().stream().filter(e -> e.getValue().equals(c[1]))
                    .map(Map.Entry::getKey).findFirst().orElse(null);
            var parsed = understanding.understand(c[2], new QueryUnderstanding.Context(previous, null, null, null, null));

            boolean intentOk = c[3].equals(LABELS.get(parsed.intent()));
            boolean timeOk = "SIMULATE".equals(c[3]) || parsed.timeScope() == TIMES.get(c[4]);
            String province = parsed.place() == null ? "-" : parsed.place().provinceCode();
            boolean placeOk = c[5].equals(province);
            boolean paramsOk = params(c[6]).equals(parsed.adjustments());
            // total, intent, time, place, params, đúng cả bốn
            int[] s = score.computeIfAbsent(c[0], k -> new int[6]);
            s[0]++;
            s[1] += intentOk ? 1 : 0;
            s[2] += timeOk ? 1 : 0;
            s[3] += placeOk ? 1 : 0;
            s[4] += paramsOk ? 1 : 0;
            boolean all = intentOk && timeOk && placeOk && paramsOk;
            s[5] += all ? 1 : 0;
            if (!all) {
                failures.add(String.format("[%s] %s => intent=%s time=%s place=%s params=%s", c[0], c[2],
                        LABELS.get(parsed.intent()), parsed.timeScope(), province, parsed.adjustments()));
            }
        }

        System.out.println("LLM: " + (useOllama ? ollamaModel() : "không dùng"));
        score.forEach((split, s) -> System.out.printf(
                "%s: %d câu | ý định %d | thời gian %d | địa điểm %d | thông số %d | đúng cả %d (%.0f%%)%n",
                split, s[0], s[1], s[2], s[3], s[4], s[5], 100.0 * s[5] / s[0]));
        failures.forEach(System.out::println);

        // Ngưỡng chống thụt lùi trên tập dev (không có LLM).
        int[] dev = score.get("dev");
        assertThat(dev[1]).isGreaterThanOrEqualTo(dev[0] * 85 / 100);
        assertThat(dev[3]).isEqualTo(dev[0]);
        assertThat(dev[4]).isEqualTo(dev[0]);
    }

    private static Map<String, Double> params(String text) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (!"-".equals(text)) {
            for (String pair : text.split(";")) {
                String[] kv = pair.split("=");
                out.put(kv[0], Double.parseDouble(kv[1]));
            }
        }
        return out;
    }

    static ProvinceGazetteer gazetteer() throws IOException {
        List<AdministrativeProvince> provinces = new ArrayList<>();
        for (String line : resource("/provinces.tsv")) {
            String[] c = line.split("\\|", -1);
            AdministrativeProvince p = new AdministrativeProvince();
            p.setId(c[0]);
            p.setName(c[1]);
            p.setMergedFrom(c[2].isEmpty() ? List.of() : List.of(c[2].split("/")));
            provinces.add(p);
        }
        AdministrativeProvinceRepository repository = mock(AdministrativeProvinceRepository.class);
        when(repository.findProvinces()).thenReturn(provinces);
        return new ProvinceGazetteer(repository);
    }

    private static String ollamaModel() {
        return System.getProperty("chatbot.eval.model", "qwen2.5:3b");
    }

    private static OllamaClient ollama() {
        AppProperties props = new AppProperties();
        props.getOllama().setModel(ollamaModel());
        props.getOllama().setReadTimeout(Duration.ofMinutes(2));
        return new OllamaClientImpl(new HttpClientConfig().ollamaRestClient(props), props, new ObjectMapper());
    }

    private static List<String> resource(String name) throws IOException {
        try (var in = UnderstandingEvalTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().toList();
        }
    }
}
