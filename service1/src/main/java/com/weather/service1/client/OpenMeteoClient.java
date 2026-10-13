package com.weather.service1.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.exception.OpenMeteoException;
import com.weather.service1.model.WeatherMetrics;
import com.weather.service1.util.TimeUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Client Open-Meteo /v1/forecast (chỉ dùng trong job nền, không bao giờ gọi trong luồng request của người dùng): thời tiết
 * hiện tại (current, job tỉnh 15 phút) và dự báo theo giờ của lưới + điểm tỉnh (hourly, job dự báo lưới 3 giờ); dự báo cho
 * cảnh báo lấy từ service2 (client/ForecastServiceClient). POST form nhiều tọa độ một lần (tối đa
 * app.weather.max-locations-per-request); phản hồi là mảng (nhiều điểm) hoặc object (1 điểm). Timeout app.weather.timeout
 * (mặc định 10s), thử lại app.weather.retries lần (mặc định 2), lần thử lại thứ n chờ n × app.weather.retry-backoff.
 */
@Slf4j
@Component
public class OpenMeteoClient {

    private static final String SOURCE = "Open-Meteo";

    /** 10 biến (giới hạn ≤10 biến / request để mỗi điểm chỉ tính 1 lượt gọi). feelsLike tính từ temp/humidity/wind. */
    public static final List<String> CURRENT_VARIABLES = List.of(
            "temperature_2m", "relative_humidity_2m", "cloud_cover", "wind_speed_10m", "wind_direction_10m",
            "wind_gusts_10m", "precipitation", "precipitation_probability", "weather_code", "is_day");

    /**
     * 16 biến theo giờ của dự báo lưới (1,6 lượt gọi / điểm; 49 giờ &lt; 14 ngày nên không tính thêm): đủ cho 12 lớp bản đồ
     * (nhiệt, cảm giác, ẩm, điểm sương, mưa, khả năng mưa, mây, gió + hướng, giật, khí áp MSL, tầm nhìn, UV, CAPE, thời tiết, ngày/đêm).
     */
    public static final List<String> GRID_VARIABLES = List.of(
            "temperature_2m", "apparent_temperature", "relative_humidity_2m", "dew_point_2m", "precipitation",
            "precipitation_probability", "cloud_cover", "wind_speed_10m", "wind_direction_10m", "wind_gusts_10m",
            "pressure_msl", "visibility", "uv_index", "cape", "weather_code", "is_day");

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
            MultiValueMap<String, String> form = OpenMeteoSupport.coordinates(part);
            form.add("current", String.join(",", CURRENT_VARIABLES));
            common(form, sea);
            out.addAll(parse(post(form), part));
        }
        return out;
    }

    /**
     * Dự báo theo giờ ({@link #GRID_VARIABLES}) cho danh sách điểm (giữ đúng thứ tự): {@code pastHours} giờ trước giờ hiện tại +
     * {@code forecastHours} giờ từ giờ hiện tại. sea=true: cell_selection=sea.
     */
    public List<PointForecast> hourly(List<Location> locations, boolean sea, int pastHours, int forecastHours) {
        List<PointForecast> out = new ArrayList<>();
        int chunk = Math.max(1, props.getMaxLocationsPerRequest());
        for (int i = 0; i < locations.size(); i += chunk) {
            List<Location> part = locations.subList(i, Math.min(locations.size(), i + chunk));
            MultiValueMap<String, String> form = OpenMeteoSupport.coordinates(part);
            form.add("hourly", String.join(",", GRID_VARIABLES));
            form.add("past_hours", String.valueOf(Math.max(0, pastHours)));
            form.add("forecast_hours", String.valueOf(Math.max(1, forecastHours)));
            common(form, sea);
            out.addAll(parseHourly(post(form), part));
        }
        return out;
    }

    private void common(MultiValueMap<String, String> form, boolean sea) {
        form.add("timezone", props.getTimezone());
        form.add("wind_speed_unit", "kmh");
        form.add("cell_selection", sea ? "sea" : "land");
    }

    private String post(MultiValueMap<String, String> form) {
        return OpenMeteoSupport.post(http, props.getOpenMeteoUrl(), form, props.getRetries(), props.getRetryBackoff(),
                mapper, SOURCE);
    }

    /** Phân tích phản hồi current: mảng (nhiều điểm) hoặc object (một điểm). */
    List<CurrentWeather> parse(String body, List<Location> locations) {
        List<JsonNode> items = OpenMeteoSupport.items(mapper, body, locations.size(), SOURCE);
        List<CurrentWeather> out = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            out.add(toCurrent(items.get(i), locations.get(i)));
        }
        return out;
    }

    /** Phân tích phản hồi hourly; điểm thiếu 'hourly.time' -> lỗi, giờ sai định dạng bị bỏ. */
    List<PointForecast> parseHourly(String body, List<Location> locations) {
        List<JsonNode> items = OpenMeteoSupport.items(mapper, body, locations.size(), SOURCE);
        List<PointForecast> out = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i);
            JsonNode h = item.path("hourly");
            JsonNode times = h.path("time");
            if (!times.isArray()) {
                throw new OpenMeteoException("Phản hồi Open-Meteo thiếu 'hourly.time'", null);
            }
            ZoneOffset offset = OpenMeteoSupport.offset(item);
            List<HourlyMetrics> hours = new ArrayList<>(times.size());
            for (int t = 0; t < times.size(); t++) {
                Instant time = OpenMeteoSupport.localTime(times.get(t).asText(), offset);
                if (time == null) {
                    continue;
                }
                Double visibility = OpenMeteoSupport.dbl(h, "visibility", t);
                Double code = OpenMeteoSupport.dbl(h, "weather_code", t);
                Double isDay = OpenMeteoSupport.dbl(h, "is_day", t);
                hours.add(new HourlyMetrics(time, new WeatherMetrics(
                        OpenMeteoSupport.dbl(h, "temperature_2m", t), OpenMeteoSupport.dbl(h, "apparent_temperature", t),
                        OpenMeteoSupport.dbl(h, "relative_humidity_2m", t), OpenMeteoSupport.dbl(h, "cloud_cover", t),
                        OpenMeteoSupport.dbl(h, "wind_speed_10m", t), OpenMeteoSupport.dbl(h, "wind_direction_10m", t),
                        OpenMeteoSupport.dbl(h, "wind_gusts_10m", t), OpenMeteoSupport.dbl(h, "precipitation", t),
                        OpenMeteoSupport.dbl(h, "precipitation_probability", t),
                        code == null ? null : code.intValue(), isDay == null ? null : isDay != 0,
                        OpenMeteoSupport.dbl(h, "dew_point_2m", t), OpenMeteoSupport.dbl(h, "pressure_msl", t),
                        // Tầm nhìn: m (Open-Meteo) -> km (đơn vị lớp bản đồ của service1).
                        visibility == null ? null : Math.round(visibility / 10.0) / 100.0,
                        OpenMeteoSupport.dbl(h, "uv_index", t), OpenMeteoSupport.dbl(h, "cape", t))));
            }
            Location location = locations.get(i);
            out.add(new PointForecast(location, item.path("latitude").asDouble(location.lat()),
                    item.path("longitude").asDouble(location.lon()), hours));
        }
        return out;
    }

    private static CurrentWeather toCurrent(JsonNode item, Location location) {
        JsonNode c = item.path("current");
        if (c.isMissingNode() || !c.has("time")) {
            throw new OpenMeteoException("Phản hồi Open-Meteo thiếu 'current'", null);
        }
        int offset = item.path("utc_offset_seconds").asInt(TimeUtils.VN_OFFSET.getTotalSeconds());
        Instant observedAt = LocalDateTime.parse(c.path("time").asText()).toInstant(ZoneOffset.ofTotalSeconds(offset));
        Double temp = OpenMeteoSupport.dbl(c, "temperature_2m");
        Double humidity = OpenMeteoSupport.dbl(c, "relative_humidity_2m");
        Double wind = OpenMeteoSupport.dbl(c, "wind_speed_10m");
        WeatherMetrics metrics = new WeatherMetrics(temp, apparentTemperature(temp, humidity, wind), humidity,
                OpenMeteoSupport.dbl(c, "cloud_cover"), wind, OpenMeteoSupport.dbl(c, "wind_direction_10m"),
                OpenMeteoSupport.dbl(c, "wind_gusts_10m"), OpenMeteoSupport.dbl(c, "precipitation"),
                OpenMeteoSupport.dbl(c, "precipitation_probability"),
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

    /** Điểm cần lấy thời tiết: id = mã vùng hoặc gridId (hoặc mã điểm biển / trạm sông). */
    public record Location(String id, double lat, double lon) {
    }

    /** Thời tiết hiện tại của một điểm; gridLat/gridLon là ô lưới Open-Meteo thực sự dùng. */
    public record CurrentWeather(Location location, double gridLat, double gridLon, Instant observedAt,
                                 WeatherMetrics metrics) {
    }

    /** Dự báo theo giờ của một điểm (đơn vị service1: gió km/h, tầm nhìn km, khí áp hPa MSL). */
    public record PointForecast(Location location, double gridLat, double gridLon, List<HourlyMetrics> hours) {
    }

    /** Một mốc giờ dự báo (đầu giờ). */
    public record HourlyMetrics(Instant time, WeatherMetrics metrics) {
    }
}
