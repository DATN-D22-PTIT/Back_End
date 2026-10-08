package com.weather.service1.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.exception.OpenMeteoException;
import com.weather.service1.util.TimeUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Client Open-Meteo Air Quality API ({@code GET app.air-quality.url}, dữ liệu CAMS): chất lượng không khí theo giờ của một điểm,
 * {@code forecast_hours} giờ từ giờ hiện tại theo múi giờ app.weather.timezone. Gọi trong luồng request của người dùng nên không
 * thử lại (timeout app.air-quality.timeout); mọi lỗi -> {@link OpenMeteoException}, phía gọi lui về bản cache cũ.
 * Phản hồi: {@code hourly.time[]} giờ địa phương "yyyy-MM-dd'T'HH:mm" (kèm utc_offset_seconds), mỗi biến một mảng cùng độ dài,
 * giờ ngoài khung dự báo của CAMS (~4–5 ngày) là null; nồng độ µg/m³ (kể cả CO), us_aqi* là chỉ số US AQI.
 */
@Component
public class AirQualityClient {

    /** Chỉ số US AQI chung và chỉ số thành phần của từng chất (để biết chất chi phối). */
    static final String US_AQI = "us_aqi";
    static final String SUB_INDEX_PREFIX = "us_aqi_";
    /** Chất có chỉ số US AQI thành phần, theo thứ tự ưu tiên khi bằng nhau (mã = tên biến Open-Meteo). */
    public static final List<String> POLLUTANTS = List.of("pm2_5", "pm10", "ozone", "nitrogen_dioxide", "sulphur_dioxide",
            "carbon_monoxide");
    /** 15 biến (Open-Meteo tính > 10 biến là nhiều lượt gọi: mỗi lần lấy ~1,5 lượt). */
    public static final List<String> HOURLY_VARIABLES = List.of(US_AQI,
            SUB_INDEX_PREFIX + "pm2_5", SUB_INDEX_PREFIX + "pm10", SUB_INDEX_PREFIX + "ozone",
            SUB_INDEX_PREFIX + "nitrogen_dioxide", SUB_INDEX_PREFIX + "sulphur_dioxide", SUB_INDEX_PREFIX + "carbon_monoxide",
            "pm2_5", "pm10", "ozone", "nitrogen_dioxide", "sulphur_dioxide", "carbon_monoxide", "dust", "uv_index");

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.AirQualityProps props;
    private final String timezone;

    public AirQualityClient(@Qualifier("airQualityRestClient") RestClient http, ObjectMapper mapper, AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.props = props.getAirQuality();
        this.timezone = props.getWeather().getTimezone();
    }

    /** {@code hours} giờ chất lượng không khí từ giờ hiện tại tại (lat, lon). Lỗi -> {@link OpenMeteoException}. */
    public AirQualityForecast hourly(double lat, double lon, int hours) {
        String body;
        try {
            body = http.get()
                    .uri(UriComponentsBuilder.fromHttpUrl(props.getUrl())
                            .queryParam("latitude", lat)
                            .queryParam("longitude", lon)
                            .queryParam("hourly", String.join(",", HOURLY_VARIABLES))
                            .queryParam("timezone", timezone)
                            .queryParam("forecast_hours", Math.max(1, hours))
                            .encode().build().toUri())
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new OpenMeteoException("Open-Meteo Air Quality trả lỗi (" + e.getStatusCode().value() + "): "
                    + reason(e.getResponseBodyAsString()), e);
        } catch (RuntimeException e) {
            throw new OpenMeteoException("Không gọi được Open-Meteo Air Quality: " + e, e);
        }
        return parse(body);
    }

    /** Phân tích phản hồi một điểm; không có mốc giờ nào -> {@link OpenMeteoException}. */
    AirQualityForecast parse(String body) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (IOException e) {
            throw new OpenMeteoException("Phản hồi Open-Meteo Air Quality không phải JSON", e);
        }
        if (root == null || !root.isObject()) {
            throw new OpenMeteoException("Phản hồi Open-Meteo Air Quality rỗng", null);
        }
        if (root.path("error").asBoolean(false)) {
            throw new OpenMeteoException("Open-Meteo Air Quality báo lỗi: " + root.path("reason").asText(), null);
        }
        JsonNode hourly = root.path("hourly");
        JsonNode times = hourly.path("time");
        if (!times.isArray() || times.isEmpty()) {
            throw new OpenMeteoException("Phản hồi Open-Meteo Air Quality thiếu 'hourly.time'", null);
        }
        ZoneOffset offset = ZoneOffset.ofTotalSeconds(root.path("utc_offset_seconds").asInt(TimeUtils.VN_OFFSET.getTotalSeconds()));
        List<Hour> out = new ArrayList<>(times.size());
        for (int i = 0; i < times.size(); i++) {
            Instant time;
            try {
                time = LocalDateTime.parse(times.get(i).asText()).toInstant(offset);
            } catch (RuntimeException e) {
                continue;
            }
            List<Double> subIndices = new ArrayList<>(POLLUTANTS.size());
            for (String p : POLLUTANTS) {
                subIndices.add(dbl(hourly, SUB_INDEX_PREFIX + p, i));
            }
            out.add(new Hour(time, dbl(hourly, US_AQI, i), subIndices, dbl(hourly, "pm2_5", i), dbl(hourly, "pm10", i),
                    dbl(hourly, "ozone", i), dbl(hourly, "nitrogen_dioxide", i), dbl(hourly, "sulphur_dioxide", i),
                    dbl(hourly, "carbon_monoxide", i), dbl(hourly, "dust", i), dbl(hourly, "uv_index", i)));
        }
        if (out.isEmpty()) {
            throw new OpenMeteoException("Phản hồi Open-Meteo Air Quality không có mốc giờ hợp lệ", null);
        }
        return new AirQualityForecast(root.path("latitude").asDouble(), root.path("longitude").asDouble(), out);
    }

    /** Giá trị thứ {@code i} của mảng biến {@code field}; thiếu biến / null / không phải số -> null. */
    private static Double dbl(JsonNode hourly, String field, int i) {
        JsonNode v = hourly.path(field).get(i);
        return v == null || !v.isNumber() ? null : v.asDouble();
    }

    private String reason(String body) {
        try {
            return mapper.readTree(body).path("reason").asText(body);
        } catch (IOException | RuntimeException e) {
            return body;
        }
    }

    /** Kết quả của một điểm: gridLat / gridLon là ô lưới CAMS Open-Meteo thực sự dùng. */
    public record AirQualityForecast(double gridLat, double gridLon, List<Hour> hours) {
    }

    /**
     * Một mốc giờ theo đơn vị của nguồn: usAqi (US AQI), subIndices = US AQI thành phần theo thứ tự {@link #POLLUTANTS} (phần tử
     * null khi thiếu), nồng độ µg/m³, uvIndex.
     */
    public record Hour(Instant time, Double usAqi, List<Double> subIndices, Double pm25, Double pm10, Double ozone,
                       Double nitrogenDioxide, Double sulphurDioxide, Double carbonMonoxide, Double dust, Double uvIndex) {
    }
}
