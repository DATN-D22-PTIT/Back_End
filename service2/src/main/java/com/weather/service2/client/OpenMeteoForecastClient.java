package com.weather.service2.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service2.config.AppProperties;
import com.weather.service2.exception.ForecastUpstreamException;
import com.weather.service2.model.DailyMetrics;
import com.weather.service2.model.WeatherMetrics;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Client Open-Meteo: endpoint dự báo (/v1/forecast, hourly + daily) và archive (quan trắc quá khứ).
 * Timeout app.forecast.timeout, thử lại app.forecast.retries lần (không thử lại 4xx), lần thử lại thứ n chờ n·retry-backoff.
 */
@Slf4j
@Component
public class OpenMeteoForecastClient {

    public static final List<String> HOURLY_VARIABLES = List.of(
            "temperature_2m", "apparent_temperature", "relative_humidity_2m", "precipitation",
            "precipitation_probability", "cloud_cover", "wind_speed_10m", "wind_direction_10m",
            "wind_gusts_10m", "surface_pressure", "uv_index", "visibility", "weather_code", "is_day");

    public static final List<String> DAILY_VARIABLES = List.of(
            "weather_code", "temperature_2m_max", "temperature_2m_min", "precipitation_probability_max",
            "precipitation_sum", "relative_humidity_2m_mean", "wind_speed_10m_max",
            "wind_direction_10m_dominant", "uv_index_max");

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.Forecast props;

    public OpenMeteoForecastClient(@Qualifier("openMeteoRestClient") RestClient http, ObjectMapper mapper,
                                   AppProperties properties) {
        this.http = http;
        this.mapper = mapper;
        this.props = properties.getForecast();
    }

    /** Dự báo 10 ngày tới cho một điểm (hourly + daily). */
    public Forecast fetchForecast(Location location) {
        String uri = UriComponentsBuilder.fromHttpUrl(props.getOpenMeteoUrl())
                .queryParam("latitude", location.lat())
                .queryParam("longitude", location.lon())
                .queryParam("hourly", String.join(",", HOURLY_VARIABLES))
                .queryParam("daily", String.join(",", DAILY_VARIABLES))
                .queryParam("timezone", props.getTimezone())
                .queryParam("wind_speed_unit", "ms")
                .queryParam("forecast_days", 10)
                .build().toUriString();
        JsonNode root = get(uri);
        return new Forecast(parseHourly(root), parseDaily(root));
    }

    /** Quan trắc giờ trong [start, end] cho một điểm (Open-Meteo Archive). */
    public List<HourlyPoint> fetchArchive(Location location, LocalDate start, LocalDate end) {
        String uri = UriComponentsBuilder.fromHttpUrl(props.getArchiveUrl())
                .queryParam("latitude", location.lat())
                .queryParam("longitude", location.lon())
                .queryParam("start_date", start.toString())
                .queryParam("end_date", end.toString())
                .queryParam("hourly", String.join(",", HOURLY_VARIABLES))
                .queryParam("timezone", props.getTimezone())
                .queryParam("wind_speed_unit", "ms")
                .build().toUriString();
        return parseHourly(get(uri));
    }

    private JsonNode get(String uri) {
        RuntimeException last = null;
        int attempts = Math.max(0, props.getRetries()) + 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                String body = http.get().uri(uri).retrieve().body(String.class);
                JsonNode root = mapper.readTree(body);
                if (root == null) {
                    throw new ForecastUpstreamException("Phản hồi Open-Meteo rỗng", null);
                }
                if (root.path("error").asBoolean(false)) {
                    throw new ForecastUpstreamException("Open-Meteo báo lỗi: " + root.path("reason").asText(), null);
                }
                return root;
            } catch (RestClientResponseException e) {
                if (e.getStatusCode().is4xxClientError()) {
                    throw new ForecastUpstreamException("Open-Meteo từ chối yêu cầu (" + e.getStatusCode().value() + ")", e);
                }
                last = e;
            } catch (IOException e) {
                throw new ForecastUpstreamException("Phản hồi Open-Meteo không phải JSON", e);
            } catch (ForecastUpstreamException e) {
                throw e;
            } catch (RuntimeException e) {
                last = e;
            }
            if (attempt < attempts) {
                log.debug("Open-Meteo lỗi lần {}/{}: {}", attempt, attempts, last.toString());
                sleep(props.getRetryBackoff().toMillis() * attempt);
            }
        }
        throw new ForecastUpstreamException("Open-Meteo không phản hồi sau " + attempts + " lần: " + last, last);
    }

    private List<HourlyPoint> parseHourly(JsonNode root) {
        JsonNode hourly = root.path("hourly");
        JsonNode times = hourly.path("time");
        int offset = root.path("utc_offset_seconds").asInt(25_200);
        ZoneOffset zoneOffset = ZoneOffset.ofTotalSeconds(offset);
        List<HourlyPoint> out = new ArrayList<>();
        for (int i = 0; i < times.size(); i++) {
            Instant time = LocalDateTime.parse(times.get(i).asText()).toInstant(zoneOffset);
            out.add(new HourlyPoint(time, metrics(hourly, i)));
        }
        return out;
    }

    private List<DailyPoint> parseDaily(JsonNode root) {
        JsonNode daily = root.path("daily");
        JsonNode dates = daily.path("time");
        List<DailyPoint> out = new ArrayList<>();
        for (int i = 0; i < dates.size(); i++) {
            DailyMetrics m = new DailyMetrics(
                    dbl(daily, "temperature_2m_max", i),
                    dbl(daily, "temperature_2m_min", i),
                    probability(daily, "precipitation_probability_max", i),
                    dbl(daily, "relative_humidity_2m_mean", i),
                    dbl(daily, "wind_speed_10m_max", i),
                    dbl(daily, "wind_direction_10m_dominant", i),
                    dbl(daily, "uv_index_max", i),
                    dbl(daily, "precipitation_sum", i),
                    integer(daily, "weather_code", i),
                    null);
            out.add(new DailyPoint(dates.get(i).asText(), m));
        }
        return out;
    }

    private static WeatherMetrics metrics(JsonNode hourly, int i) {
        return new WeatherMetrics(
                dbl(hourly, "temperature_2m", i),
                dbl(hourly, "apparent_temperature", i),
                dbl(hourly, "relative_humidity_2m", i),
                dbl(hourly, "cloud_cover", i),
                dbl(hourly, "wind_speed_10m", i),
                dbl(hourly, "wind_direction_10m", i),
                dbl(hourly, "wind_gusts_10m", i),
                dbl(hourly, "precipitation", i),
                dbl(hourly, "precipitation", i),
                probability(hourly, "precipitation_probability", i),
                dbl(hourly, "surface_pressure", i),
                dbl(hourly, "uv_index", i),
                dbl(hourly, "visibility", i),
                integer(hourly, "weather_code", i),
                bool(hourly, "is_day", i));
    }

    private static Double dbl(JsonNode node, String field, int i) {
        JsonNode arr = node.get(field);
        if (arr == null || !arr.isArray() || i >= arr.size()) {
            return null;
        }
        JsonNode v = arr.get(i);
        return v == null || v.isNull() || !v.isNumber() ? null : v.asDouble();
    }

    /** Open-Meteo trả xác suất theo %, BA quy ước 0-1 nên chia 100. */
    private static Double probability(JsonNode node, String field, int i) {
        Double v = dbl(node, field, i);
        return v == null ? null : v / 100.0;
    }

    private static Integer integer(JsonNode node, String field, int i) {
        JsonNode arr = node.get(field);
        if (arr == null || !arr.isArray() || i >= arr.size()) {
            return null;
        }
        JsonNode v = arr.get(i);
        return v == null || v.isNull() || !v.isNumber() ? null : v.asInt();
    }

    private static Boolean bool(JsonNode node, String field, int i) {
        JsonNode arr = node.get(field);
        if (arr == null || !arr.isArray() || i >= arr.size()) {
            return null;
        }
        JsonNode v = arr.get(i);
        return v == null || v.isNull() ? null : v.asInt() != 0;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ForecastUpstreamException("Bị ngắt khi chờ thử lại Open-Meteo", e);
        }
    }

    /** Điểm cần lấy dữ liệu: regionCode = mã vùng, lat/lon = tâm vùng. */
    public record Location(String regionCode, double lat, double lon) {
    }

    public record HourlyPoint(Instant time, WeatherMetrics metrics) {
    }

    public record DailyPoint(String date, DailyMetrics metrics) {
    }

    public record Forecast(List<HourlyPoint> hourly, List<DailyPoint> daily) {
    }
}
