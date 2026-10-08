package com.weather.service1.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.exception.OpenMeteoException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Phần dùng chung của các client Open-Meteo (forecast, marine, flood): gửi POST form nhiều tọa độ / GET có thử lại (không thử
 * lại 4xx, lần thử lại thứ n chờ n × backoff), tách phản hồi mảng (nhiều điểm) / object (một điểm), đọc mảng theo giờ / ngày.
 * Mọi lỗi -> {@link OpenMeteoException}.
 */
@Slf4j
final class OpenMeteoSupport {

    private OpenMeteoSupport() {
    }

    /** Form latitude / longitude (phân tách bằng dấu phẩy) của các điểm, giữ đúng thứ tự. */
    static MultiValueMap<String, String> coordinates(List<OpenMeteoClient.Location> part) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("latitude", part.stream().map(l -> String.valueOf(l.lat())).collect(Collectors.joining(",")));
        form.add("longitude", part.stream().map(l -> String.valueOf(l.lon())).collect(Collectors.joining(",")));
        return form;
    }

    /** POST form tới {@code url}; {@code source} là tên nguồn trong thông điệp lỗi / log. */
    static String post(RestClient http, String url, MultiValueMap<String, String> form, int retries, Duration backoff,
                       ObjectMapper mapper, String source) {
        return withRetry(() -> http.post().uri(url)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)
                .body(form)
                .retrieve()
                .body(String.class), retries, backoff, mapper, source);
    }

    /** GET {@code uri} (đã mã hóa). */
    static String get(RestClient http, java.net.URI uri, int retries, Duration backoff, ObjectMapper mapper, String source) {
        return withRetry(() -> http.get().uri(uri)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(String.class), retries, backoff, mapper, source);
    }

    private static String withRetry(Supplier<String> call, int retries, Duration backoff, ObjectMapper mapper, String source) {
        RuntimeException last = null;
        int attempts = Math.max(0, retries) + 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return call.get();
            } catch (RestClientResponseException e) {
                // 4xx (vd. tham số sai) không thử lại.
                if (e.getStatusCode().is4xxClientError()) {
                    throw new OpenMeteoException(source + " từ chối yêu cầu (" + e.getStatusCode().value() + "): "
                            + reason(mapper, e.getResponseBodyAsString()), e);
                }
                last = e;
            } catch (RuntimeException e) {
                last = e;
            }
            if (attempt < attempts) {
                log.debug("{} lỗi lần {}/{}: {}", source, attempt, attempts, last.toString());
                sleep(backoff.toMillis() * attempt, source);
            }
        }
        throw new OpenMeteoException(source + " không phản hồi sau " + attempts + " lần: " + last, last);
    }

    /** Các điểm của phản hồi (đúng {@code expected} điểm, theo thứ tự tọa độ đã gửi). */
    static List<JsonNode> items(ObjectMapper mapper, String body, int expected, String source) {
        JsonNode root;
        try {
            root = body == null ? null : mapper.readTree(body);
        } catch (IOException e) {
            throw new OpenMeteoException("Phản hồi " + source + " không phải JSON", e);
        }
        if (root == null || root.isMissingNode()) {
            throw new OpenMeteoException("Phản hồi " + source + " rỗng", null);
        }
        if (root.isObject() && root.path("error").asBoolean(false)) {
            throw new OpenMeteoException(source + " báo lỗi: " + root.path("reason").asText(), null);
        }
        List<JsonNode> items = new ArrayList<>();
        if (root.isArray()) {
            root.forEach(items::add);
        } else {
            items.add(root);
        }
        if (items.size() != expected) {
            throw new OpenMeteoException(source + " trả " + items.size() + " điểm, cần " + expected, null);
        }
        return items;
    }

    /** Độ lệch múi giờ của một điểm (utc_offset_seconds, mặc định +07:00). */
    static ZoneOffset offset(JsonNode item) {
        return ZoneOffset.ofTotalSeconds(item.path("utc_offset_seconds").asInt(7 * 3600));
    }

    /** Giờ địa phương "yyyy-MM-dd'T'HH:mm" của nguồn -> Instant; sai định dạng -> null. */
    static Instant localTime(String text, ZoneOffset offset) {
        try {
            return LocalDateTime.parse(text).toInstant(offset);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Phần tử thứ {@code i} của mảng {@code field} trong {@code block} (hourly / daily); thiếu / null / không phải số -> null. */
    static Double dbl(JsonNode block, String field, int i) {
        JsonNode v = block.path(field).get(i);
        return v == null || !v.isNumber() ? null : v.asDouble();
    }

    static Double dbl(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || !v.isNumber() ? null : v.asDouble();
    }

    static String reason(ObjectMapper mapper, String body) {
        try {
            return mapper.readTree(body).path("reason").asText(body);
        } catch (IOException | RuntimeException e) {
            return body;
        }
    }

    private static void sleep(long millis, String source) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OpenMeteoException("Bị ngắt khi chờ thử lại " + source, e);
        }
    }
}
