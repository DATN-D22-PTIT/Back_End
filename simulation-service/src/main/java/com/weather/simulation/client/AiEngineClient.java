package com.weather.simulation.client;

import com.weather.simulation.client.dto.EngineEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.simulation.client.dto.EngineHealth;
import com.weather.simulation.client.dto.EngineSimulateRequest;
import com.weather.simulation.client.dto.EngineSimulateResponse;
import com.weather.simulation.config.AppProperties;
import com.weather.simulation.constant.AiEngineContract;
import com.weather.simulation.exception.AiEngineException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Client ai-engine (Python FastAPI, app.ai-engine.base-url, hợp đồng 2.3):
 * <ul>
 *     <li>GET /health: trạng thái + danh sách model đã nạp (timeout ngắn, không ném lỗi: không gọi được -> reachable=false).</li>
 *     <li>POST /v1/simulate: chạy mô phỏng; thử lại app.ai-engine.retries lần khi lỗi kết nối (không thử lại khi engine đã
 *     trả lời lỗi). 503 {@code model.unavailable} -> {@link AiEngineException.Kind#MODEL_UNAVAILABLE}.</li>
 *     <li>POST /v1/models/reload: nạp lại các model DEPLOYED (sau khi đổi trạng thái model).</li>
 * </ul>
 * Trường lạ trong phản hồi bị bỏ qua (engine có thể trả thêm failedModels, lastReloadAt...). Lỗi engine: 503
 * model.unavailable, 400 / 422 request.invalid, 500 model.failed (-> phiên FAILED kèm thông báo).
 */
@Slf4j
@Component
public class AiEngineClient {

    private final RestClient http;
    private final RestClient healthHttp;
    private final ObjectMapper mapper;
    private final AppProperties.AiEngine props;

    public AiEngineClient(@Qualifier("aiEngineRestClient") RestClient http,
                          @Qualifier("aiEngineHealthRestClient") RestClient healthHttp,
                          ObjectMapper mapper, AppProperties properties) {
        this.http = http;
        this.healthHttp = healthHttp;
        this.mapper = mapper;
        this.props = properties.getAiEngine();
    }

    /** GET /health; không gọi được hoặc phản hồi sai -> {@link EngineHealth#unreachable}. Không ném lỗi. */
    public EngineHealth health() {
        Instant now = Instant.now();
        try {
            String body = healthHttp.get().uri(AiEngineContract.HEALTH_PATH).retrieve().body(String.class);
            return parseHealth(body, now);
        } catch (RestClientException | JsonProcessingException | IllegalArgumentException e) {
            log.debug("ai-engine /health không phản hồi: {}", e.toString());
            return EngineHealth.unreachable(now);
        }
    }

    /** POST /v1/models/reload; trả trạng thái sau khi nạp lại. */
    public EngineHealth reloadModels() {
        try {
            String body = http.post().uri(AiEngineContract.RELOAD_PATH).retrieve().body(String.class);
            return parseHealth(body, Instant.now());
        } catch (RestClientResponseException e) {
            throw new AiEngineException(AiEngineException.Kind.ENGINE_ERROR,
                    "ai-engine reload trả " + e.getStatusCode().value(), e);
        } catch (RestClientException | JsonProcessingException | IllegalArgumentException e) {
            throw new AiEngineException(AiEngineException.Kind.UNREACHABLE, "ai-engine reload lỗi: " + e.getMessage(), e);
        }
    }

    /** GET /v1/events: các đợt thời tiết có thật engine mô phỏng được. */
    public List<EngineEvent> events() {
        try {
            String body = http.get().uri(AiEngineContract.EVENTS_PATH).retrieve().body(String.class);
            return List.of(mapper.readValue(body == null ? "[]" : body, EngineEvent[].class));
        } catch (RestClientResponseException e) {
            throw fromResponse(e);
        } catch (RestClientException | JsonProcessingException e) {
            throw new AiEngineException(AiEngineException.Kind.UNREACHABLE, "ai-engine events lỗi: " + e.getMessage(), e);
        }
    }

    /** POST /v1/simulate. */
    public EngineSimulateResponse simulate(EngineSimulateRequest request) {
        String json;
        try {
            json = mapper.writeValueAsString(request);
        } catch (JsonProcessingException e) {
            throw new AiEngineException(AiEngineException.Kind.ENGINE_ERROR, "Không tạo được request mô phỏng", e);
        }
        int attempts = Math.max(0, props.getRetries()) + 1;
        RuntimeException last = null;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                String body = http.post().uri(AiEngineContract.SIMULATE_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON)
                        .body(json)
                        .retrieve()
                        .body(String.class);
                return parseSimulate(body);
            } catch (RestClientResponseException e) {
                throw fromResponse(e);
            } catch (ResourceAccessException e) {
                last = new AiEngineException(AiEngineException.Kind.UNREACHABLE,
                        "Không kết nối được ai-engine: " + e.getMessage(), e);
            } catch (RestClientException e) {
                throw new AiEngineException(AiEngineException.Kind.ENGINE_ERROR, "Lỗi gọi ai-engine: " + e.getMessage(), e);
            }
            if (attempt < attempts) {
                log.debug("ai-engine /v1/simulate lỗi kết nối lần {}/{}", attempt, attempts);
                sleep(props.getRetryBackoff().toMillis() * attempt);
            }
        }
        throw last;
    }

    private EngineHealth parseHealth(String body, Instant checkedAt) throws JsonProcessingException {
        JsonNode root = mapper.readTree(body == null ? "" : body);
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("Phản hồi /health không phải JSON object");
        }
        List<EngineHealth.LoadedModel> models = new ArrayList<>();
        for (JsonNode m : root.path("loadedModels")) {
            models.add(new EngineHealth.LoadedModel(text(m, "id"), text(m, "name"), text(m, "version"), text(m, "purpose")));
        }
        return new EngineHealth(true, text(root, "status"), text(root, "version"), models, checkedAt);
    }

    private EngineSimulateResponse parseSimulate(String body) {
        try {
            EngineSimulateResponse response = mapper.readValue(body == null ? "" : body, EngineSimulateResponse.class);
            if (response == null || response.results() == null) {
                throw new AiEngineException(AiEngineException.Kind.ENGINE_ERROR, "Phản hồi mô phỏng thiếu results", null);
            }
            return response;
        } catch (JsonProcessingException e) {
            throw new AiEngineException(AiEngineException.Kind.ENGINE_ERROR, "Phản hồi mô phỏng không hợp lệ", e);
        }
    }

    private AiEngineException fromResponse(RestClientResponseException e) {
        int status = e.getStatusCode().value();
        String code = null;
        String message = null;
        try {
            JsonNode err = mapper.readTree(e.getResponseBodyAsString());
            code = text(err, "code");
            message = text(err, "message");
        } catch (JsonProcessingException | IllegalArgumentException ignored) {
            // Thân lỗi không phải JSON: chỉ dùng mã HTTP.
        }
        String detail = "ai-engine trả " + status + (code == null ? "" : " " + code) + (message == null ? "" : ": " + message);
        if (status == HttpStatus.SERVICE_UNAVAILABLE.value()
                && (code == null || AiEngineContract.MODEL_UNAVAILABLE_CODE.equals(code))) {
            return new AiEngineException(AiEngineException.Kind.MODEL_UNAVAILABLE, detail, e);
        }
        if (e.getStatusCode().is4xxClientError()) {
            return new AiEngineException(AiEngineException.Kind.REJECTED, detail, e);
        }
        return new AiEngineException(AiEngineException.Kind.ENGINE_ERROR, detail, e);
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(Math.max(0, millis));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
