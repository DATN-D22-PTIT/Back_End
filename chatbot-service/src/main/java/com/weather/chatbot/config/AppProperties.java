package com.weather.chatbot.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** Cấu hình app.* của chatbot-service (Ollama local, các service nội bộ và giới hạn hội thoại). */
@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Ollama ollama = new Ollama();
    private Llm llm = new Llm();
    private Services services = new Services();
    private Chat chat = new Chat();

    @Getter
    @Setter
    public static class Ollama {
        private String baseUrl = "http://localhost:11434";
        private String model = "qwen2.5:3b";
        private Duration connectTimeout = Duration.ofSeconds(3);
        private Duration readTimeout = Duration.ofSeconds(30);
        private double temperature = 0.1;
        private String keepAlive = "24h";
        private int numPredict = 120;
        private int numCtx = 4096;
        private boolean enablePolish = false;
        private String systemPromptPolish;
    }

    /** LLM ngoài (OpenAI-compatible, vd. Groq) viết câu trả lời; khóa chỉ đặt qua biến môi trường. */
    @Getter
    @Setter
    public static class Llm {
        private boolean enabled = true;
        private String baseUrl = "https://api.groq.com/openai/v1";
        private String model = "qwen/qwen3.8-27b";
        private String apiKey = "";
        private Duration connectTimeout = Duration.ofSeconds(3);
        private Duration readTimeout = Duration.ofSeconds(12);
        private double temperature = 0.4;
        private int maxTokens = 400;
        /** Mức suy luận của model (none | low | ...); để trống nếu nhà cung cấp không hỗ trợ. */
        private String reasoningEffort = "none";
        /** Thời gian không gọi LLM sau một lần lỗi / vượt hạn mức. */
        private Duration cooldown = Duration.ofSeconds(30);
        private int maxAnswerChars = 900;
    }

    @Getter
    @Setter
    public static class Services {
        private String service1BaseUrl = "http://SERVICE1";
        private String service2BaseUrl = "http://SERVICE2";
        private String simulationBaseUrl = "http://SIMULATION-SERVICE";
        private Duration connectTimeout = Duration.ofSeconds(3);
        private Duration readTimeout = Duration.ofSeconds(30);
    }

    /** Ngưỡng để đưa ra lời khuyên trong câu trả lời thời tiết (°C, %, m/s). */
    @Getter
    @Setter
    public static class Advice {
        private double coldTemp = 18;
        private double coolTemp = 22;
        private double warmTemp = 30;
        private double hotTemp = 35;
        private int rainPossiblePercent = 30;
        private int rainLikelyPercent = 50;
        private double highUv = 6;
        private double strongWind = 8;
    }

    @Getter
    @Setter
    public static class Chat {
        private int maxHistoryMessages = 10;
        private int maxPromptLength = 2000;
        private Duration simulationPollTimeout = Duration.ofSeconds(20);
        private Duration simulationPollInterval = Duration.ofSeconds(1);
        /** Thời gian giữ lịch sử trò chuyện (TTL index, xem MongoIndexInitializer). */
        private Duration retention = Duration.ofDays(7);
        private Advice advice = new Advice();
    }
}
