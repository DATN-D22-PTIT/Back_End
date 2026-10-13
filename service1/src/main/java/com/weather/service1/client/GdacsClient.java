package com.weather.service1.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.exception.GdacsException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Client GDACS (Global Disaster Alert and Coordination System, EC-JRC / Liên Hợp Quốc; chỉ dùng trong job nền):
 * <ul>
 *   <li>{@link #events}: {@code GET app.storm.event-list-url?eventlist=TC&fromDate=&toDate=&alertlevel=} - GeoJSON
 *       FeatureCollection, mỗi feature một bão (properties eventid, episodeid, eventname, alertlevel, iscurrent, fromdate,
 *       todate theo UTC; geometry = vị trí mới nhất). Không có sự kiện -> HTTP 204;</li>
 *   <li>{@link #track}: GeoJSON của một lượt ({@code app.storm.track-url}, datareport/resources/TC/&lt;id&gt;/geojson_&lt;id&gt;_
 *       &lt;episode&gt;.geojson): feature Point "Point_&lt;n&gt;" là điểm đường đi (latitude, longitude, windspeed km/h, trackdate
 *       "dd/MM/yyyy HH:mm:ss" UTC; polygonlabel "previous position" = điểm quá khứ, điểm đầu tiên không phải quá khứ là vị trí
 *       hiện tại, sau đó là dự báo), feature "Poly_Cones" là nón dự báo. Lượt không tồn tại -> HTTP 403/404.</li>
 * </ul>
 * Thử lại app.storm.retries lần (không thử lại 4xx); mọi lỗi -> {@link GdacsException}.
 */
@Slf4j
@Component
public class GdacsClient {

    private static final String PREVIOUS = "previous position";
    private static final Pattern TRACK_POINT = Pattern.compile("^Point_(\\d+)$");
    private static final String CONE = "Poly_Cones";
    private static final DateTimeFormatter TRACK_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
    private static final TypeReference<Map<String, Object>> GEOMETRY = new TypeReference<>() {
    };

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.StormProps props;

    public GdacsClient(@Qualifier("gdacsRestClient") RestClient http, ObjectMapper mapper, AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.props = props.getStorm();
    }

    /** Sự kiện bão có thời gian giao với [from, to] (ngày UTC). */
    public List<Event> events(LocalDate from, LocalDate to) {
        URI uri = UriComponentsBuilder.fromHttpUrl(props.getEventListUrl())
                .queryParam("eventlist", "TC")
                .queryParam("fromDate", from.toString())
                .queryParam("toDate", to.toString())
                .queryParam("alertlevel", props.getAlertLevels())
                .encode().build().toUri();
        return parseEvents(get(uri));
    }

    /** Đường đi + nón dự báo của một lượt. */
    public Track track(String eventId, int episodeId) {
        String url = props.getTrackUrl().replace("{eventId}", eventId).replace("{episodeId}", String.valueOf(episodeId));
        String body = get(URI.create(url));
        if (body == null || body.isBlank()) {
            throw new GdacsException("GDACS không có đường đi của " + eventId + "/" + episodeId, null);
        }
        return parseTrack(body);
    }

    List<Event> parseEvents(String body) {
        if (body == null || body.isBlank()) {
            return List.of();
        }
        JsonNode root = read(body);
        List<Event> out = new ArrayList<>();
        for (JsonNode f : root.path("features")) {
            JsonNode p = f.path("properties");
            if (!"TC".equalsIgnoreCase(p.path("eventtype").asText("TC")) || !p.hasNonNull("eventid")) {
                continue;
            }
            JsonNode coords = f.path("geometry").path("coordinates");
            out.add(new Event(p.path("eventid").asText(), p.path("episodeid").asInt(0), p.path("eventname").asText(null),
                    p.path("alertlevel").asText(null), "true".equalsIgnoreCase(p.path("iscurrent").asText()),
                    utc(p.path("fromdate").asText(null)), utc(p.path("todate").asText(null)),
                    coords.isArray() && coords.size() >= 2 ? coords.get(1).asDouble() : null,
                    coords.isArray() && coords.size() >= 2 ? coords.get(0).asDouble() : null));
        }
        return out;
    }

    Track parseTrack(String body) {
        JsonNode root = read(body);
        List<IndexedPoint> indexed = new ArrayList<>();
        Map<String, Object> cone = null;
        for (JsonNode f : root.path("features")) {
            JsonNode p = f.path("properties");
            String cls = p.path("Class").asText("");
            JsonNode g = f.path("geometry");
            if (CONE.equals(cls) && g.isObject()) {
                cone = mapper.convertValue(g, GEOMETRY);
                continue;
            }
            Matcher m = TRACK_POINT.matcher(cls);
            if (!m.matches() || !"Point".equals(g.path("type").asText())) {
                continue;
            }
            Instant time = trackDate(p.path("trackdate").asText(null));
            Double lat = number(p.path("latitude"));
            Double lon = number(p.path("longitude"));
            JsonNode coords = g.path("coordinates");
            if (lat == null && coords.size() >= 2) {
                lat = coords.get(1).asDouble();
            }
            if (lon == null && coords.size() >= 2) {
                lon = coords.get(0).asDouble();
            }
            if (time == null || lat == null || lon == null) {
                continue;
            }
            indexed.add(new IndexedPoint(Integer.parseInt(m.group(1)), new Point(time, lat, lon, number(p.path("windspeed")),
                    PREVIOUS.equalsIgnoreCase(p.path("polygonlabel").asText("").trim()))));
        }
        indexed.sort(Comparator.comparing((IndexedPoint i) -> i.point().time()).thenComparing(IndexedPoint::index));
        return new Track(indexed.stream().map(IndexedPoint::point).toList(), cone);
    }

    private String get(URI uri) {
        return withRetry(() -> http.get().uri(uri).accept(MediaType.APPLICATION_JSON, MediaType.ALL)
                .retrieve().body(String.class), uri);
    }

    private String withRetry(Supplier<String> call, URI uri) {
        RuntimeException last = null;
        int attempts = Math.max(0, props.getRetries()) + 1;
        for (int attempt = 1; attempt <= attempts; attempt++) {
            try {
                return call.get();
            } catch (RestClientResponseException e) {
                if (e.getStatusCode().is4xxClientError()) {
                    throw new GdacsException("GDACS từ chối yêu cầu (" + e.getStatusCode().value() + "): " + uri, e);
                }
                last = e;
            } catch (RuntimeException e) {
                last = e;
            }
            if (attempt < attempts) {
                log.debug("GDACS lỗi lần {}/{}: {}", attempt, attempts, last.toString());
                try {
                    Thread.sleep(props.getRetryBackoff().toMillis() * attempt);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new GdacsException("Bị ngắt khi chờ thử lại GDACS", e);
                }
            }
        }
        throw new GdacsException("GDACS không phản hồi sau " + attempts + " lần: " + last, last);
    }

    private JsonNode read(String body) {
        try {
            return mapper.readTree(body);
        } catch (IOException e) {
            throw new GdacsException("Phản hồi GDACS không phải JSON", e);
        }
    }

    /** "2026-08-18T12:00:00" (UTC, không kèm múi giờ) -> Instant; sai -> null. */
    static Instant utc(String text) {
        try {
            return text == null || text.isBlank() ? null : LocalDateTime.parse(text).toInstant(ZoneOffset.UTC);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Instant trackDate(String text) {
        try {
            return text == null || text.isBlank() ? null : LocalDateTime.parse(text.trim(), TRACK_DATE).toInstant(ZoneOffset.UTC);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Số trong GeoJSON của GDACS có thể là chuỗi ("74.0736"). */
    private static Double number(JsonNode n) {
        if (n == null || n.isNull() || n.isMissingNode()) {
            return null;
        }
        if (n.isNumber()) {
            return n.asDouble();
        }
        try {
            return Double.parseDouble(n.asText().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Một sự kiện bão của event list (vị trí lat / lon mới nhất, thời gian UTC). */
    public record Event(String eventId, int episodeId, String name, String alertLevel, boolean current, Instant from,
                        Instant to, Double lat, Double lon) {
    }

    /** Một điểm đường đi: past = điểm quá khứ ("previous position"), windKmh = gió duy trì. */
    public record Point(Instant time, double lat, double lon, Double windKmh, boolean past) {
    }

    /** Đường đi theo thời gian và nón dự báo (GeoJSON geometry, có thể null). */
    public record Track(List<Point> points, Map<String, Object> cone) {

        /** Vị trí hiện tại: điểm đầu tiên không phải quá khứ (không có thì điểm cuối). */
        public Optional<Point> current() {
            return points.stream().filter(p -> !p.past()).findFirst()
                    .or(() -> points.isEmpty() ? Optional.empty() : Optional.of(points.get(points.size() - 1)));
        }
    }

    private record IndexedPoint(int index, Point point) {
    }
}
