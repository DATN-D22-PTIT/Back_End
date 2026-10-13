package com.weather.service1.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.exception.OpenMeteoException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Client Open-Meteo Flood API ({@code GET app.flood.url}, lưu lượng sông GloFAS ô 0,05°, m³/s; chỉ dùng trong job nền):
 * <ul>
 *   <li>{@link #daily}: river_discharge + river_discharge_max / _min (tổ hợp) của nhiều trạm, pastDays ngày qua +
 *       forecastDays ngày tới (37 ngày = 2,64 lượt gọi / trạm);</li>
 *   <li>{@link #history}: river_discharge của một trạm trong [start, end] (3 năm ~ 78 lượt gọi) để tính ngưỡng.</li>
 * </ul>
 * Thử lại app.flood.retries lần (không thử lại 4xx); mọi lỗi -> {@link OpenMeteoException}.
 */
@Component
public class FloodClient {

    private static final String SOURCE = "Open-Meteo Flood";
    public static final List<String> DAILY_VARIABLES = List.of("river_discharge", "river_discharge_max", "river_discharge_min");
    static final String HISTORY_VARIABLE = "river_discharge";

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.FloodProps props;
    private final String timezone;
    private final int maxLocations;

    public FloodClient(@Qualifier("floodRestClient") RestClient http, ObjectMapper mapper, AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.props = props.getFlood();
        this.timezone = props.getWeather().getTimezone();
        this.maxLocations = Math.max(1, props.getWeather().getMaxLocationsPerRequest());
    }

    /** Lưu lượng theo ngày của các trạm (giữ đúng thứ tự). */
    public List<StationDaily> daily(List<OpenMeteoClient.Location> locations, int pastDays, int forecastDays) {
        List<StationDaily> out = new ArrayList<>();
        for (int i = 0; i < locations.size(); i += maxLocations) {
            List<OpenMeteoClient.Location> part = locations.subList(i, Math.min(locations.size(), i + maxLocations));
            URI uri = base(part)
                    .queryParam("daily", String.join(",", DAILY_VARIABLES))
                    .queryParam("past_days", Math.max(0, pastDays))
                    .queryParam("forecast_days", Math.max(1, forecastDays))
                    .encode().build().toUri();
            out.addAll(parse(OpenMeteoSupport.get(http, uri, props.getRetries(), props.getRetryBackoff(), mapper, SOURCE), part));
        }
        return out;
    }

    /** river_discharge theo ngày của một trạm trong [start, end]; ngày không có số liệu có discharge null. */
    public List<Day> history(OpenMeteoClient.Location location, LocalDate start, LocalDate end) {
        URI uri = base(List.of(location))
                .queryParam("daily", HISTORY_VARIABLE)
                .queryParam("start_date", start.toString())
                .queryParam("end_date", end.toString())
                .encode().build().toUri();
        String body = OpenMeteoSupport.get(http, uri, props.getRetries(), props.getRetryBackoff(), mapper, SOURCE);
        return parse(body, List.of(location)).get(0).days();
    }

    private UriComponentsBuilder base(List<OpenMeteoClient.Location> part) {
        return UriComponentsBuilder.fromHttpUrl(props.getUrl())
                .queryParam("latitude", part.stream().map(l -> String.valueOf(l.lat())).collect(Collectors.joining(",")))
                .queryParam("longitude", part.stream().map(l -> String.valueOf(l.lon())).collect(Collectors.joining(",")))
                .queryParam("timezone", timezone);
    }

    /** Phân tích phản hồi (mảng nhiều trạm hoặc object một trạm); ngày sai định dạng bị bỏ. */
    List<StationDaily> parse(String body, List<OpenMeteoClient.Location> locations) {
        List<JsonNode> items = OpenMeteoSupport.items(mapper, body, locations.size(), SOURCE);
        List<StationDaily> out = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i);
            JsonNode d = item.path("daily");
            JsonNode dates = d.path("time");
            if (!dates.isArray()) {
                throw new OpenMeteoException("Phản hồi " + SOURCE + " thiếu 'daily.time'", null);
            }
            List<Day> days = new ArrayList<>(dates.size());
            for (int t = 0; t < dates.size(); t++) {
                LocalDate date;
                try {
                    date = LocalDate.parse(dates.get(t).asText());
                } catch (RuntimeException e) {
                    continue;
                }
                days.add(new Day(date, OpenMeteoSupport.dbl(d, "river_discharge", t),
                        OpenMeteoSupport.dbl(d, "river_discharge_max", t), OpenMeteoSupport.dbl(d, "river_discharge_min", t)));
            }
            out.add(new StationDaily(locations.get(i), OpenMeteoSupport.dbl(item, "latitude"),
                    OpenMeteoSupport.dbl(item, "longitude"), days));
        }
        return out;
    }

    /** Lưu lượng theo ngày của một trạm; gridLat / gridLon là ô GloFAS thực sự dùng. */
    public record StationDaily(OpenMeteoClient.Location location, Double gridLat, Double gridLon, List<Day> days) {
    }

    /** Một ngày (giờ địa phương), m³/s: discharge = river_discharge, max / min = của tổ hợp (null khi nguồn không có). */
    public record Day(LocalDate date, Double discharge, Double max, Double min) {
    }
}
