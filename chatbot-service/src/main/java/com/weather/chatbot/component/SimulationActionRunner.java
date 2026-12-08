package com.weather.chatbot.component;

import com.weather.chatbot.constant.SessionStatus;
import com.weather.chatbot.client.WeatherPlatformClient;
import com.weather.chatbot.config.AppProperties;
import com.weather.chatbot.constant.ChatRoles;
import com.weather.chatbot.constant.ExplainTexts;
import com.weather.chatbot.model.ChatMessage;
import com.weather.chatbot.model.PendingSimulationAction;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.weather.chatbot.util.ValueUtils.stringOr;

/**
 * Chạy kịch bản mô phỏng sau khi người dùng bấm xác nhận: tạo kịch bản, chạy, chờ phiên xong rồi ghi kết quả (hoặc lỗi) vào
 * thẻ hành động và nội dung tin nhắn.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SimulationActionRunner {

    private final WeatherPlatformClient platformClient;
    private final IntentFallbackParser parser;
    private final AnswerWriter answerWriter;
    private final FactSheetBuilder factSheets;
    private final AppProperties props;

    /** Chạy hành động; không ném lỗi: thất bại được ghi vào {@code action} (FAILED) và nội dung tin nhắn. */
    public void run(PendingSimulationAction action, ChatMessage message, String bearerToken) {
        try {
            Instant start = Instant.now().truncatedTo(ChronoUnit.HOURS);
            Map<String, Object> area = new LinkedHashMap<>();
            area.put("type", action.getTargetType());
            if ("ZONE".equals(action.getTargetType())) {
                area.put("zoneCode", action.getRegionCode());
            } else {
                area.put("regionCode", action.getRegionCode());
            }

            Map<String, Object> scenarioPayload = new LinkedHashMap<>();
            scenarioPayload.put("name", action.getScenarioName());
            scenarioPayload.put("description", "Tạo từ Trợ lý AI WeatherTwin");
            scenarioPayload.put("area", area);
            scenarioPayload.put("period", Map.of(
                    "start", start.toString(),
                    "hours", action.getHorizonHours()
            ));
            scenarioPayload.put("adjustedParams", action.getModifications());
            if (action.getMode() != null) {
                scenarioPayload.put("mode", action.getMode());
            }

            Map<String, Object> scenario = platformClient.createScenario(scenarioPayload, bearerToken);
            String scenarioId = stringOr(scenario.get("id"), null);
            if (scenarioId == null) {
                throw new IllegalStateException("Không nhận được ID kịch bản từ simulation-service");
            }
            action.setScenarioId(scenarioId);

            Map<String, Object> runSession = platformClient.runScenario(
                    scenarioId, "Chạy qua xác nhận Trợ lý AI", bearerToken);
            String sessionId = stringOr(runSession.get("id"), null);
            if (sessionId == null) {
                throw new IllegalStateException("Không nhận được ID phiên mô phỏng từ simulation-service");
            }
            action.setSessionId(sessionId);

            Map<String, Object> finalSession = waitForSession(sessionId, bearerToken);
            String status = stringOr(finalSession.get("status"), SessionStatus.RUNNING);

            if (SessionStatus.FAILED.equalsIgnoreCase(status)) {
                action.setStatus(ChatRoles.ACTION_FAILED);
                action.setErrorMessage(stringOr(finalSession.get("errorMessage"), "Phiên mô phỏng thất bại"));
                action.setResolvedAt(Instant.now());
                message.setContent("Phiên mô phỏng thất bại: " + action.getErrorMessage());
            } else {
                action.setStatus(ChatRoles.ACTION_CONFIRMED);
                action.setResolvedAt(Instant.now());
                if (SessionStatus.COMPLETED.equalsIgnoreCase(status)) {
                    Map<String, Object> series = platformClient.getSessionRegionResults(
                            sessionId, action.getRegionCode(), bearerToken);
                    AnswerWriter.Written written = answerWriter.write(ExplainTexts.QUESTION,
                            factSheets.simulation(finalSession, series),
                            parser.buildSimulationExplanation(finalSession, series, "vi"), "vi", ExplainTexts.HINT);
                    message.setContent("Đã chạy xong mô phỏng (phiên " + sessionId + ").\n\n" + written.text());
                } else {
                    message.setContent("Đã khởi chạy mô phỏng thành công (phiên " + sessionId
                            + ", trạng thái hiện tại: " + status + "). Bạn có thể xem trực tiếp ở trang Mô phỏng.");
                }
            }
        } catch (Exception ex) {
            log.warn("Lỗi khi thực thi mô phỏng từ xác nhận chatbot: {}", ex.getMessage());
            action.setStatus(ChatRoles.ACTION_FAILED);
            action.setErrorMessage(ex.getMessage());
            action.setResolvedAt(Instant.now());
            message.setContent("Không thể chạy mô phỏng: " + ex.getMessage());
        }
    }

    private Map<String, Object> waitForSession(String sessionId, String bearerToken) throws InterruptedException {
        long deadline = System.currentTimeMillis() + props.getChat().getSimulationPollTimeout().toMillis();
        long intervalMs = Math.max(500L, props.getChat().getSimulationPollInterval().toMillis());
        Map<String, Object> session = platformClient.getSession(sessionId, bearerToken);
        while (System.currentTimeMillis() < deadline) {
            String status = stringOr(session.get("status"), "");
            if (SessionStatus.COMPLETED.equalsIgnoreCase(status) || SessionStatus.FAILED.equalsIgnoreCase(status)) {
                return session;
            }
            Thread.sleep(intervalMs);
            session = platformClient.getSession(sessionId, bearerToken);
        }
        return session;
    }
}
