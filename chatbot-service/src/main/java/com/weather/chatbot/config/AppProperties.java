package com.weather.chatbot.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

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
        /** Model điều phối bằng công cụ (cần gọi công cụ tốt): khác model viết câu trả lời ở trên. */
        private String agentModel = "openai/gpt-oss-120b";
        private String agentReasoningEffort = "low";
        private double agentTemperature = 0.2;
        private int agentMaxTokens = 700;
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

    /** Chế độ agent: LLM tự chọn công cụ; lỗi hoặc không dùng được thì lùi về luồng luật + câu mẫu. */
    @Getter
    @Setter
    public static class Agent {
        private boolean enabled = true;
        /** Số vòng gọi công cụ tối đa cho một câu hỏi. */
        private int maxSteps = 4;
        /** Sau khi công cụ chạy xong, nhờ model viết văn (app.llm.model) thay vì model điều phối viết tiếp. */
        private boolean writerEnabled = true;
        /** Số tin nhắn gần nhất đưa vào ngữ cảnh. */
        private int historyMessages = 8;
        /** Đường dẫn file prompt hệ thống ngoài (đọc lại mỗi lần, sửa không cần build); trống thì dùng prompts/agent-system.md. */
        private String promptFile = "";
        /**
         * Agent dự phòng chạy trên Ollama (model fine-tune ở ai-training/chatbot) khi LLM ngoài không dùng được: chỉ chọn
         * công cụ + tham số hoặc một câu mẫu; số liệu và câu trả lời vẫn do luồng luật lấy / viết. Xem LocalAgent.
         */
        private boolean localEnabled = true;
        private String localModel = "weathertwin-agent";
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
        private Agent agent = new Agent();
        /**
         * Khái niệm chưa có tiêu chuẩn chính thức (docs/tieu-chuan-khi-tuong.md): luồng dự phòng nói rõ không kết luận, chỉ nêu
         * số liệu. Xem UnsupportedTerms.
         */
        private List<String> unsupportedTerms = new ArrayList<>();
        /**
         * Cụm có trong văn bản (QĐ 18/2021: nắng nóng, rét hại) hoặc là tên hiện tượng (không khí lạnh): chứa từ của
         * unsupportedTerms nhưng không phải nhận xét chủ quan, nên không bị nói là "chưa có tiêu chí". Xem UnsupportedTerms.
         */
        private List<String> standardPhrases = new ArrayList<>();
    }
}
