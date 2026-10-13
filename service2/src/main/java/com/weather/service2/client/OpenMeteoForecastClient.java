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
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Client Open-Meteo: endpoint dự báo (/v1/forecast, hourly + daily) và archive (quan trắc quá khứ).
 * Timeout app.forecast.timeout, thử lại app.forecast.retries lần (không thử lại 4xx), lần thử lại thứ n chờ n·retry-backoff.
 * Gió lấy theo m/s (wind_speed_unit=ms), xác suất mưa đổi % -> 0..1; các đơn vị khác giữ như Open-Meteo trả.
 * Hạn mức Open-Meteo tính theo số biến: một request = (số biến hourly + daily) / 10 lượt (với ≤ 14 ngày).
 */
@Slf4j
@Component
public class OpenMeteoForecastClient {

    /** Đơn vị gió của mọi request (m/s). */
    public static final String WIND_SPEED_UNIT = "ms";

    /** 41 biến theo giờ của /v1/forecast (đã thử live ở Hà Nội, Sa Pa: đều có số liệu). */
    public static final List<String> HOURLY_VARIABLES = List.of(
            "temperature_2m", "apparent_temperature", "relative_humidity_2m", "dew_point_2m", "wet_bulb_temperature_2m",
            "precipitation", "rain", "showers", "snowfall", "precipitation_probability", "weather_code", "is_day",
            "pressure_msl", "surface_pressure", "cloud_cover", "cloud_cover_low", "cloud_cover_mid", "cloud_cover_high",
            "visibility", "wind_speed_10m", "wind_direction_10m", "wind_gusts_10m", "wind_speed_100m",
            "wind_direction_100m", "cape", "lifted_index", "convective_inhibition", "freezing_level_height",
            "boundary_layer_height", "total_column_integrated_water_vapour", "uv_index", "uv_index_clear_sky",
            "sunshine_duration", "shortwave_radiation", "direct_radiation", "diffuse_radiation",
            "et0_fao_evapotranspiration", "vapour_pressure_deficit", "soil_temperature_0cm", "soil_moisture_0_to_1cm",
            "soil_moisture_1_to_3cm");

    /**
     * 23 biến theo ngày của /v1/forecast. Độ ẩm trung bình ngày không lấy (relative_humidity_2m_mean): tự tính từ số liệu giờ.
     */
    public static final List<String> DAILY_VARIABLES = List.of(
            "weather_code", "temperature_2m_max", "temperature_2m_min", "temperature_2m_mean",
            "apparent_temperature_max", "apparent_temperature_min", "sunrise", "sunset", "daylight_duration",
            "sunshine_duration", "uv_index_max", "uv_index_clear_sky_max", "precipitation_sum", "rain_sum",
            "showers_sum", "snowfall_sum", "precipitation_hours", "precipitation_probability_max", "wind_speed_10m_max",
            "wind_gusts_10m_max", "wind_direction_10m_dominant", "shortwave_radiation_sum", "et0_fao_evapotranspiration");

    /**
     * 20 biến theo giờ của Archive (quan trắc, đúng 2 lượt hạn mức / request ≤ 14 ngày). Đã thử live 2026-10-07: archive
     * chấp nhận cả visibility, uv_index, precipitation_probability nhưng trả toàn null (đơn vị "undefined") nên bỏ.
     */
    public static final List<String> ARCHIVE_VARIABLES = List.of(
            "temperature_2m", "apparent_temperature", "relative_humidity_2m", "dew_point_2m", "precipitation", "rain",
            "showers", "weather_code", "is_day", "pressure_msl", "surface_pressure", "cloud_cover", "cloud_cover_low",
            "cloud_cover_mid", "cloud_cover_high", "wind_speed_10m", "wind_direction_10m", "wind_gusts_10m",
            "shortwave_radiation", "et0_fao_evapotranspiration");

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.Forecast props;

    public OpenMeteoForecastClient(@Qualifier("openMeteoRestClient") RestClient http, ObjectMapper mapper,
                                   AppProperties properties) {
        this.http = http;
        this.mapper = mapper;
        this.props = properties.getForecast();
    }

    /** Dự báo app.forecast.forecast-days ngày tới cho một điểm (hourly + daily, chưa có chỉ số tính thêm). */
    public Forecast fetchForecast(Location location) {
        String uri = UriComponentsBuilder.fromHttpUrl(props.getOpenMeteoUrl())
                .queryParam("latitude", location.lat())
                .queryParam("longitude", location.lon())
                .queryParam("hourly", String.join(",", HOURLY_VARIABLES))
                .queryParam("daily", String.join(",", DAILY_VARIABLES))
                .queryParam("timezone", props.getTimezone())
                .queryParam("wind_speed_unit", WIND_SPEED_UNIT)
                .queryParam("forecast_days", props.getForecastDays())
                .build().toUriString();
        JsonNode root = get(uri);
        return new Forecast(parseHourly(root), parseDaily(root));
    }

    /** Quan trắc giờ trong [start, end] cho một điểm (Open-Meteo Archive, ARCHIVE_VARIABLES; chỉ số khác null). */
    public List<HourlyPoint> fetchArchive(Location location, LocalDate start, LocalDate end) {
        String uri = UriComponentsBuilder.fromHttpUrl(props.getArchiveUrl())
                .queryParam("latitude", location.lat())
                .queryParam("longitude", location.lon())
                .queryParam("start_date", start.toString())
                .queryParam("end_date", end.toString())
                .queryParam("hourly", String.join(",", ARCHIVE_VARIABLES))
                .queryParam("timezone", props.getTimezone())
                .queryParam("wind_speed_unit", WIND_SPEED_UNIT)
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
        ZoneOffset zoneOffset = offset(root);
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
        ZoneOffset zoneOffset = offset(root);
        List<DailyPoint> out = new ArrayList<>();
        for (int i = 0; i < dates.size(); i++) {
            DailyMetrics m = DailyMetrics.builder()
                    .tempMax(dbl(daily, "temperature_2m_max", i))
                    .tempMin(dbl(daily, "temperature_2m_min", i))
                    .tempMean(dbl(daily, "temperature_2m_mean", i))
                    .feelsLikeMax(dbl(daily, "apparent_temperature_max", i))
                    .feelsLikeMin(dbl(daily, "apparent_temperature_min", i))
                    .sunrise(localTime(daily, "sunrise", i, zoneOffset))
                    .sunset(localTime(daily, "sunset", i, zoneOffset))
                    .daylightDuration(dbl(daily, "daylight_duration", i))
                    .sunshineDuration(dbl(daily, "sunshine_duration", i))
                    .uvIndexMax(dbl(daily, "uv_index_max", i))
                    .uvIndexClearSkyMax(dbl(daily, "uv_index_clear_sky_max", i))
                    .precipitationSum(dbl(daily, "precipitation_sum", i))
                    .rainSum(dbl(daily, "rain_sum", i))
                    .showersSum(dbl(daily, "showers_sum", i))
                    .snowfallSum(dbl(daily, "snowfall_sum", i))
                    .precipitationHours(dbl(daily, "precipitation_hours", i))
                    .precipitationProbability(probability(daily, "precipitation_probability_max", i))
                    .windSpeedMax(dbl(daily, "wind_speed_10m_max", i))
                    .windGustsMax(dbl(daily, "wind_gusts_10m_max", i))
                    .windDirectionDominant(dbl(daily, "wind_direction_10m_dominant", i))
                    .shortwaveRadiationSum(dbl(daily, "shortwave_radiation_sum", i))
                    .et0Sum(dbl(daily, "et0_fao_evapotranspiration", i))
                    .weatherCode(integer(daily, "weather_code", i))
                    .build();
            out.add(new DailyPoint(dates.get(i).asText(), m));
        }
        return out;
    }

    /** Ánh xạ một mốc giờ; biến không có trong phản hồi (vd. archive) -> null. */
    private static WeatherMetrics metrics(JsonNode hourly, int i) {
        return WeatherMetrics.builder()
                .temp(dbl(hourly, "temperature_2m", i))
                .feelsLike(dbl(hourly, "apparent_temperature", i))
                .humidity(dbl(hourly, "relative_humidity_2m", i))
                .dewPoint(dbl(hourly, "dew_point_2m", i))
                .wetBulb(dbl(hourly, "wet_bulb_temperature_2m", i))
                .precipitation(dbl(hourly, "precipitation", i))
                .rain(dbl(hourly, "rain", i))
                .showers(dbl(hourly, "showers", i))
                .snowfall(dbl(hourly, "snowfall", i))
                .precipitationProbability(probability(hourly, "precipitation_probability", i))
                .weatherCode(integer(hourly, "weather_code", i))
                .isDay(bool(hourly, "is_day", i))
                .pressure(dbl(hourly, "pressure_msl", i))
                .surfacePressure(dbl(hourly, "surface_pressure", i))
                .cloudCover(dbl(hourly, "cloud_cover", i))
                .cloudCoverLow(dbl(hourly, "cloud_cover_low", i))
                .cloudCoverMid(dbl(hourly, "cloud_cover_mid", i))
                .cloudCoverHigh(dbl(hourly, "cloud_cover_high", i))
                .visibility(dbl(hourly, "visibility", i))
                .windSpeed(dbl(hourly, "wind_speed_10m", i))
                .windDirection(dbl(hourly, "wind_direction_10m", i))
                .windGusts(dbl(hourly, "wind_gusts_10m", i))
                .windSpeed100m(dbl(hourly, "wind_speed_100m", i))
                .windDirection100m(dbl(hourly, "wind_direction_100m", i))
                .cape(dbl(hourly, "cape", i))
                .liftedIndex(dbl(hourly, "lifted_index", i))
                .convectiveInhibition(dbl(hourly, "convective_inhibition", i))
                .freezingLevelHeight(dbl(hourly, "freezing_level_height", i))
                .boundaryLayerHeight(dbl(hourly, "boundary_layer_height", i))
                .precipitableWater(dbl(hourly, "total_column_integrated_water_vapour", i))
                .uvIndex(dbl(hourly, "uv_index", i))
                .uvIndexClearSky(dbl(hourly, "uv_index_clear_sky", i))
                .sunshineDuration(dbl(hourly, "sunshine_duration", i))
                .shortwaveRadiation(dbl(hourly, "shortwave_radiation", i))
                .directRadiation(dbl(hourly, "direct_radiation", i))
                .diffuseRadiation(dbl(hourly, "diffuse_radiation", i))
                .et0(dbl(hourly, "et0_fao_evapotranspiration", i))
                .vapourPressureDeficit(dbl(hourly, "vapour_pressure_deficit", i))
                .soilTemperature(dbl(hourly, "soil_temperature_0cm", i))
                .soilMoisture(dbl(hourly, "soil_moisture_0_to_1cm", i))
                .soilMoistureDeep(dbl(hourly, "soil_moisture_1_to_3cm", i))
                .build();
    }

    /** Lệch giờ của phản hồi (với tham số timezone, Open-Meteo trả giờ địa phương không kèm offset). */
    private static ZoneOffset offset(JsonNode root) {
        return ZoneOffset.ofTotalSeconds(root.path("utc_offset_seconds").asInt(25_200));
    }

    /** Giờ địa phương dạng yyyy-MM-ddTHH:mm (sunrise / sunset) -> Instant; thiếu / sai định dạng -> null. */
    private static Instant localTime(JsonNode node, String field, int i, ZoneOffset zoneOffset) {
        JsonNode arr = node.get(field);
        if (arr == null || !arr.isArray() || i >= arr.size() || !arr.get(i).isTextual()) {
            return null;
        }
        try {
            return LocalDateTime.parse(arr.get(i).asText()).toInstant(zoneOffset);
        } catch (DateTimeParseException e) {
            return null;
        }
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
