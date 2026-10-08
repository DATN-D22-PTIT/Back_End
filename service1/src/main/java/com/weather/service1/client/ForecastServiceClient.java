package com.weather.service1.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.constant.ApiPaths;
import com.weather.service1.exception.ForecastServiceException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Client dự báo theo giờ của service2 (chủ của hourly_forecasts): {@code GET /api/v1/forecast/hourly?locationId=&hours=} qua
 * Eureka (RestClient @LoadBalanced, base URL app.advisory.forecast-service.base-url, host = service id). locationId = mã tỉnh
 * (_id của administrative_boundaries, vd. "01"); không truyền date nên service2 trả từ giờ hiện tại, {@code hours} mốc
 * (tối đa app.forecast.max-hours = 72 của service2). Đơn vị theo hợp đồng service2: °C, %, m/s, mm, m, J/kg, cm;
 * precipitationProbability 0–1; đọc cả dewPoint, windGusts, cape, snowfallCm, thunderRisk, isDay.
 * Thử lại app.advisory.forecast-service.retries lần (không thử lại 4xx trừ 429), lần thứ n chờ n × retry-backoff.
 */
@Slf4j
@Component
public class ForecastServiceClient {

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.ForecastService props;

    public ForecastServiceClient(@Qualifier("forecastServiceRestClient") RestClient http, ObjectMapper mapper,
                                 AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.props = props.getAdvisory().getForecastService();
    }

    /** Dự báo {@code hours} giờ từ giờ hiện tại của một tỉnh. Lỗi -> {@link ForecastServiceException}. */
    public HourlyForecast hourly(String locationId, int hours) {
        RuntimeException last = null;
        int attempts = Math.max(0, props.getRetries()) + 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                String body = http.get()
                        .uri(b -> b.path(ApiPaths.SERVICE2_FORECAST_HOURLY)
                                .queryParam("locationId", locationId)
                                .queryParam("hours", hours)
                                .build())
                        .accept(MediaType.APPLICATION_JSON)
                        .retrieve()
                        .body(String.class);
                return parse(body);
            } catch (RestClientResponseException e) {
                if (e.getStatusCode().is4xxClientError() && e.getStatusCode().value() != 429) {
                    throw new ForecastServiceException("service2 từ chối yêu cầu (" + e.getStatusCode().value() + ") cho "
                            + locationId, e);
                }
                last = e;
            } catch (ForecastServiceException e) {
                throw e;
            } catch (RuntimeException e) {
                last = e;
            }
            if (attempt < attempts) {
                log.debug("service2 lỗi lần {}/{} ({}): {}", attempt, attempts, locationId, last.toString());
                sleep(props.getRetryBackoff().toMillis() * attempt);
            }
        }
        throw new ForecastServiceException("service2 không phản hồi sau " + attempts + " lần: " + last, last);
    }

    /** Phân tích envelope ApiResponse của service2 ({@code data.items[]}, {@code data.meta.stale}). */
    HourlyForecast parse(String body) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (IOException e) {
            throw new ForecastServiceException("Phản hồi service2 không phải JSON", e);
        }
        if (root == null || !root.path("success").asBoolean(false) || !root.path("data").isObject()) {
            throw new ForecastServiceException("Phản hồi service2 không thành công: "
                    + (root == null ? "rỗng" : root.path("code").asText("")), null);
        }
        JsonNode data = root.path("data");
        List<HourlyItem> items = new ArrayList<>();
        for (JsonNode i : data.path("items")) {
            Instant time = instant(i.path("time").asText(null));
            if (time == null) {
                continue;
            }
            JsonNode isDay = i.get("isDay");
            items.add(new HourlyItem(time, dbl(i, "temperature"), dbl(i, "humidity"), dbl(i, "dewPoint"),
                    dbl(i, "precipitationMm"), dbl(i, "precipitationProbability"), dbl(i, "windSpeed"),
                    dbl(i, "windGusts"), dbl(i, "visibility"), dbl(i, "cape"), dbl(i, "snowfallCm"),
                    i.path("thunderRisk").isTextual() ? i.get("thunderRisk").asText() : null,
                    isDay != null && isDay.isBoolean() ? isDay.asBoolean() : null));
        }
        return new HourlyForecast(data.path("locationId").asText(null), instant(data.path("generatedAt").asText(null)),
                data.path("meta").path("stale").asBoolean(false), items);
    }

    private static Instant instant(String iso) {
        try {
            return iso == null || iso.isBlank() ? null : OffsetDateTime.parse(iso).toInstant();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Double dbl(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || !v.isNumber() ? null : v.asDouble();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ForecastServiceException("Bị ngắt khi chờ thử lại service2", e);
        }
    }

    /** Kết quả của service2: generatedAt = lượt phát hành, stale = service2 trả bản cũ (Open-Meteo lỗi). */
    public record HourlyForecast(String locationId, Instant generatedAt, boolean stale, List<HourlyItem> items) {
    }

    /**
     * Một mốc giờ theo đơn vị của service2 (°C, %, mm, xác suất 0–1, m/s, m, J/kg, cm). dewPoint / windGusts / cape / snowfallCm /
     * thunderRisk / isDay thiếu (service2 bản cũ) thì null: dewPoint khi đó được tính bằng công thức Magnus, gió giật thiếu thì
     * luật gió chỉ dùng tốc độ gió, không có thunderRisk thì không cảnh báo dông.
     */
    public record HourlyItem(Instant time, Double temperature, Double humidity, Double dewPoint, Double precipitationMm,
                             Double precipitationProbability, Double windSpeed, Double windGusts, Double visibility,
                             Double cape, Double snowfallCm, String thunderRisk, Boolean isDay) {
    }
}
