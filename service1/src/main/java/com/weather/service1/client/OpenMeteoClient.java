package com.weather.service1.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.exception.OpenMeteoException;
import com.weather.service1.model.ForecastMetrics;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.util.TimeUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Client Open-Meteo /v1/forecast (chỉ dùng trong job nền, không bao giờ gọi trong luồng request của người dùng): thời tiết
 * hiện tại (current) và dự báo theo giờ (hourly). POST form nhiều tọa độ một lần; phản hồi là mảng (nhiều điểm) hoặc object (1 điểm). Timeout app.weather.timeout (mặc định 10s),
 * thử lại app.weather.retries lần (mặc định 2), lần thử lại thứ n chờ n × app.weather.retry-backoff.
 */
@Slf4j
@Component
public class OpenMeteoClient {

    /** 10 biến (giới hạn ≤10 biến / request để mỗi điểm chỉ tính 1 lượt gọi). feelsLike tính từ temp/humidity/wind. */
    public static final List<String> CURRENT_VARIABLES = List.of(
            "temperature_2m", "relative_humidity_2m", "cloud_cover", "wind_speed_10m", "wind_direction_10m",
            "wind_gusts_10m", "precipitation", "precipitation_probability", "weather_code", "is_day");

    /** 10 biến dự báo theo giờ (≤10 biến: mỗi điểm vẫn chỉ tính 1 lượt gọi). */
    public static final List<String> HOURLY_VARIABLES = List.of(
            "temperature_2m", "apparent_temperature", "relative_humidity_2m", "dew_point_2m", "precipitation",
            "precipitation_probability", "weather_code", "wind_speed_10m", "wind_gusts_10m", "visibility");

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.Weather props;

    public OpenMeteoClient(@Qualifier("openMeteoRestClient") RestClient http, ObjectMapper mapper, AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.props = props.getWeather();
    }

    /**
     * Thời tiết hiện tại cho danh sách điểm (giữ đúng thứ tự). sea=true: cell_selection=sea (điểm đảo xa bờ).
     */
    public List<CurrentWeather> current(List<Location> locations, boolean sea) {
        List<CurrentWeather> out = new ArrayList<>();
        int chunk = Math.max(1, props.getMaxLocationsPerRequest());
        for (int i = 0; i < locations.size(); i += chunk) {
            List<Location> part = locations.subList(i, Math.min(locations.size(), i + chunk));
            out.addAll(parse(postWithRetry(form(part, sea)), part));
        }
        return out;
    }

    /**
     * Dự báo theo giờ cho danh sách điểm đất liền (cell_selection=land, giữ đúng thứ tự), gộp tối đa
     * app.weather.max-locations-per-request điểm mỗi request: {@code pastHours} giờ đã qua (tính từ giờ hiện tại) cộng
     * {@code forecastHours} giờ tới, giờ theo app.weather.timezone.
     */
    public List<HourlySeries> hourly(List<Location> locations, int pastHours, int forecastHours) {
        List<HourlySeries> out = new ArrayList<>();
        int chunk = Math.max(1, props.getMaxLocationsPerRequest());
        for (int i = 0; i < locations.size(); i += chunk) {
            List<Location> part = locations.subList(i, Math.min(locations.size(), i + chunk));
            MultiValueMap<String, String> form = coordinates(part);
            form.add("hourly", String.join(",", HOURLY_VARIABLES));
            form.add("past_hours", String.valueOf(Math.max(0, pastHours)));
            form.add("forecast_hours", String.valueOf(Math.max(1, forecastHours)));
            form.add("timezone", props.getTimezone());
            form.add("wind_speed_unit", "kmh");
            form.add("cell_selection", "land");
            out.addAll(parseHourly(postWithRetry(form), part));
        }
        return out;
    }

    private MultiValueMap<String, String> form(List<Location> part, boolean sea) {
        MultiValueMap<String, String> form = coordinates(part);
        form.add("current", String.join(",", CURRENT_VARIABLES));
        form.add("timezone", props.getTimezone());
        form.add("wind_speed_unit", "kmh");
        form.add("cell_selection", sea ? "sea" : "land");
        return form;
    }

    private static MultiValueMap<String, String> coordinates(List<Location> part) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("latitude", part.stream().map(l -> String.valueOf(l.lat())).collect(Collectors.joining(",")));
        form.add("longitude", part.stream().map(l -> String.valueOf(l.lon())).collect(Collectors.joining(",")));
        return form;
    }

    private String postWithRetry(MultiValueMap<String, String> form) {
        RuntimeException last = null;
        int attempts = Math.max(0, props.getRetries()) + 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return http.post().uri(props.getOpenMeteoUrl())
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .accept(MediaType.APPLICATION_JSON)
                        .body(form)
                        .retrieve()
                        .body(String.class);
            } catch (RestClientResponseException e) {
                // 4xx (vd. tham số sai) không thử lại.
                if (e.getStatusCode().is4xxClientError()) {
                    throw new OpenMeteoException("Open-Meteo từ chối yêu cầu (" + e.getStatusCode().value() + "): "
                            + reason(e.getResponseBodyAsString()), e);
                }
                last = e;
            } catch (RuntimeException e) {
                last = e;
            }
            if (attempt < attempts) {
                log.debug("Open-Meteo lỗi lần {}/{}: {}", attempt, attempts, last.toString());
                sleep(props.getRetryBackoff().toMillis() * attempt);
            }
        }
        throw new OpenMeteoException("Open-Meteo không phản hồi sau " + attempts + " lần: " + last, last);
    }

    /** Phân tích phản hồi: mảng (nhiều điểm) hoặc object (một điểm). */
    List<CurrentWeather> parse(String body, List<Location> locations) {
        List<JsonNode> items = items(body, locations.size());
        List<CurrentWeather> out = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            out.add(toCurrent(items.get(i), locations.get(i)));
        }
        return out;
    }

    /** Phân tích phản hồi dự báo theo giờ: mảng (nhiều điểm) hoặc object (một điểm), mỗi điểm một mảng "hourly". */
    List<HourlySeries> parseHourly(String body, List<Location> locations) {
        List<JsonNode> items = items(body, locations.size());
        List<HourlySeries> out = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            out.add(toHourly(items.get(i), locations.get(i)));
        }
        return out;
    }

    /** Các điểm của phản hồi (đúng {@code expected} điểm, theo thứ tự tọa độ đã gửi). */
    private List<JsonNode> items(String body, int expected) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (IOException e) {
            throw new OpenMeteoException("Phản hồi Open-Meteo không phải JSON", e);
        }
        if (root == null) {
            throw new OpenMeteoException("Phản hồi Open-Meteo rỗng", null);
        }
        if (root.isObject() && root.path("error").asBoolean(false)) {
            throw new OpenMeteoException("Open-Meteo báo lỗi: " + root.path("reason").asText(), null);
        }
        List<JsonNode> items = new ArrayList<>();
        if (root.isArray()) {
            root.forEach(items::add);
        } else {
            items.add(root);
        }
        if (items.size() != expected) {
            throw new OpenMeteoException("Open-Meteo trả " + items.size() + " điểm, cần " + expected, null);
        }
        return items;
    }

    private static HourlySeries toHourly(JsonNode item, Location location) {
        JsonNode h = item.path("hourly");
        JsonNode times = h.path("time");
        if (!times.isArray()) {
            throw new OpenMeteoException("Phản hồi Open-Meteo thiếu 'hourly.time'", null);
        }
        ZoneOffset offset = ZoneOffset.ofTotalSeconds(item.path("utc_offset_seconds").asInt(TimeUtils.VN_OFFSET.getTotalSeconds()));
        List<HourlyPoint> points = new ArrayList<>(times.size());
        for (int i = 0; i < times.size(); i++) {
            Instant time = LocalDateTime.parse(times.get(i).asText()).toInstant(offset);
            Double code = at(h, "weather_code", i);
            points.add(new HourlyPoint(time, new ForecastMetrics(at(h, "temperature_2m", i), at(h, "apparent_temperature", i),
                    at(h, "relative_humidity_2m", i), at(h, "dew_point_2m", i), at(h, "wind_speed_10m", i),
                    at(h, "wind_gusts_10m", i), at(h, "precipitation", i), at(h, "precipitation_probability", i),
                    at(h, "visibility", i), code == null ? null : code.intValue())));
        }
        return new HourlySeries(location, points);
    }

    /** Phần tử thứ i của mảng biến {@code field} (thiếu biến / null / không phải số -> null). */
    private static Double at(JsonNode hourly, String field, int i) {
        JsonNode v = hourly.path(field).path(i);
        return v.isNumber() ? v.asDouble() : null;
    }

    private static CurrentWeather toCurrent(JsonNode item, Location location) {
        JsonNode c = item.path("current");
        if (c.isMissingNode() || !c.has("time")) {
            throw new OpenMeteoException("Phản hồi Open-Meteo thiếu 'current'", null);
        }
        int offset = item.path("utc_offset_seconds").asInt(TimeUtils.VN_OFFSET.getTotalSeconds());
        Instant observedAt = LocalDateTime.parse(c.path("time").asText()).toInstant(ZoneOffset.ofTotalSeconds(offset));
        Double temp = dbl(c, "temperature_2m");
        Double humidity = dbl(c, "relative_humidity_2m");
        Double wind = dbl(c, "wind_speed_10m");
        WeatherMetrics metrics = new WeatherMetrics(temp, apparentTemperature(temp, humidity, wind), humidity,
                dbl(c, "cloud_cover"), wind, dbl(c, "wind_direction_10m"), dbl(c, "wind_gusts_10m"),
                dbl(c, "precipitation"), dbl(c, "precipitation_probability"),
                c.hasNonNull("weather_code") ? c.get("weather_code").asInt() : null,
                c.hasNonNull("is_day") ? c.get("is_day").asInt() != 0 : null);
        return new CurrentWeather(location, item.path("latitude").asDouble(location.lat()),
                item.path("longitude").asDouble(location.lon()), observedAt, metrics);
    }

    /**
     * Nhiệt độ cảm nhận (Australian BoM / Steadman, không bức xạ): AT = Ta + 0.33·e − 0.70·ws − 4.00,
     * e = rh/100 · 6.105 · exp(17.27·Ta / (237.7 + Ta)) (hPa), ws m/s.
     */
    static Double apparentTemperature(Double temp, Double humidity, Double windKmh) {
        if (temp == null || humidity == null || windKmh == null) {
            return temp;
        }
        double e = humidity / 100.0 * 6.105 * Math.exp(17.27 * temp / (237.7 + temp));
        double at = temp + 0.33 * e - 0.70 * (windKmh / 3.6) - 4.00;
        return Math.round(at * 10) / 10.0;
    }

    private static Double dbl(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() || !v.isNumber() ? null : v.asDouble();
    }

    private String reason(String body) {
        try {
            return mapper.readTree(body).path("reason").asText(body);
        } catch (IOException | RuntimeException e) {
            return body;
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OpenMeteoException("Bị ngắt khi chờ thử lại Open-Meteo", e);
        }
    }

    /** Điểm cần lấy thời tiết: id = mã vùng hoặc gridId. */
    public record Location(String id, double lat, double lon) {
    }

    /** Thời tiết hiện tại của một điểm; gridLat/gridLon là ô lưới Open-Meteo thực sự dùng. */
    public record CurrentWeather(Location location, double gridLat, double gridLon, Instant observedAt,
                                 WeatherMetrics metrics) {
    }

    /** Dự báo theo giờ của một điểm, theo thứ tự thời gian. */
    public record HourlySeries(Location location, List<HourlyPoint> points) {
    }

    /** Chỉ số dự báo tại một mốc giờ. */
    public record HourlyPoint(Instant time, ForecastMetrics metrics) {
    }
}
