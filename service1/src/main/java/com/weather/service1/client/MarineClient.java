package com.weather.service1.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.exception.OpenMeteoException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * Client Open-Meteo Marine Weather API ({@code POST app.marine.url}, chỉ dùng trong job nền): sóng, sóng gió, sóng lừng,
 * nhiệt độ mặt nước, dòng chảy, mực nước theo giờ + sóng lớn nhất / hướng chủ đạo / chu kỳ lớn nhất theo ngày của nhiều điểm
 * một lần (tối đa app.weather.max-locations-per-request), app.marine.forecast-days ngày, múi giờ app.weather.timezone.
 * 14 biến = 1,4 lượt gọi / điểm. Thử lại app.marine.retries lần; mọi lỗi -> {@link OpenMeteoException}.
 * Đơn vị của nguồn: m, s, độ, °C, dòng chảy km/h (mapper đổi sang m/s).
 */
@Component
public class MarineClient {

    private static final String SOURCE = "Open-Meteo Marine";

    public static final List<String> HOURLY_VARIABLES = List.of(
            "wave_height", "wave_direction", "wave_period", "wind_wave_height", "swell_wave_height", "swell_wave_direction",
            "swell_wave_period", "sea_surface_temperature", "ocean_current_velocity", "ocean_current_direction",
            "sea_level_height_msl");
    public static final List<String> DAILY_VARIABLES = List.of("wave_height_max", "wave_direction_dominant", "wave_period_max");

    private final RestClient http;
    private final ObjectMapper mapper;
    private final AppProperties.MarineProps props;
    private final String timezone;
    private final int maxLocations;

    public MarineClient(@Qualifier("marineRestClient") RestClient http, ObjectMapper mapper, AppProperties props) {
        this.http = http;
        this.mapper = mapper;
        this.props = props.getMarine();
        this.timezone = props.getWeather().getTimezone();
        this.maxLocations = Math.max(1, props.getWeather().getMaxLocationsPerRequest());
    }

    /** Dự báo biển của các điểm (giữ đúng thứ tự). */
    public List<PointForecast> forecast(List<OpenMeteoClient.Location> locations) {
        List<PointForecast> out = new ArrayList<>();
        for (int i = 0; i < locations.size(); i += maxLocations) {
            List<OpenMeteoClient.Location> part = locations.subList(i, Math.min(locations.size(), i + maxLocations));
            MultiValueMap<String, String> form = OpenMeteoSupport.coordinates(part);
            form.add("hourly", String.join(",", HOURLY_VARIABLES));
            form.add("daily", String.join(",", DAILY_VARIABLES));
            form.add("forecast_days", String.valueOf(Math.max(1, props.getForecastDays())));
            form.add("timezone", timezone);
            String body = OpenMeteoSupport.post(http, props.getUrl(), form, props.getRetries(), props.getRetryBackoff(),
                    mapper, SOURCE);
            out.addAll(parse(body, part));
        }
        return out;
    }

    /** Phân tích phản hồi (mảng nhiều điểm hoặc object một điểm). */
    List<PointForecast> parse(String body, List<OpenMeteoClient.Location> locations) {
        List<JsonNode> items = OpenMeteoSupport.items(mapper, body, locations.size(), SOURCE);
        List<PointForecast> out = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
            JsonNode item = items.get(i);
            ZoneOffset offset = OpenMeteoSupport.offset(item);
            JsonNode h = item.path("hourly");
            JsonNode times = h.path("time");
            if (!times.isArray()) {
                throw new OpenMeteoException("Phản hồi " + SOURCE + " thiếu 'hourly.time'", null);
            }
            List<Hour> hours = new ArrayList<>(times.size());
            for (int t = 0; t < times.size(); t++) {
                Instant time = OpenMeteoSupport.localTime(times.get(t).asText(), offset);
                if (time != null) {
                    hours.add(new Hour(time, OpenMeteoSupport.dbl(h, "wave_height", t), OpenMeteoSupport.dbl(h, "wave_direction", t),
                            OpenMeteoSupport.dbl(h, "wave_period", t), OpenMeteoSupport.dbl(h, "wind_wave_height", t),
                            OpenMeteoSupport.dbl(h, "swell_wave_height", t), OpenMeteoSupport.dbl(h, "swell_wave_direction", t),
                            OpenMeteoSupport.dbl(h, "swell_wave_period", t), OpenMeteoSupport.dbl(h, "sea_surface_temperature", t),
                            OpenMeteoSupport.dbl(h, "ocean_current_velocity", t),
                            OpenMeteoSupport.dbl(h, "ocean_current_direction", t),
                            OpenMeteoSupport.dbl(h, "sea_level_height_msl", t)));
                }
            }
            JsonNode d = item.path("daily");
            JsonNode dates = d.path("time");
            List<Day> days = new ArrayList<>();
            for (int t = 0; dates.isArray() && t < dates.size(); t++) {
                days.add(new Day(dates.get(t).asText(), OpenMeteoSupport.dbl(d, "wave_height_max", t),
                        OpenMeteoSupport.dbl(d, "wave_direction_dominant", t), OpenMeteoSupport.dbl(d, "wave_period_max", t)));
            }
            out.add(new PointForecast(locations.get(i), OpenMeteoSupport.dbl(item, "latitude"),
                    OpenMeteoSupport.dbl(item, "longitude"), hours, days));
        }
        return out;
    }

    /** Dự báo của một điểm: gridLat / gridLon là ô mô hình sóng thực sự dùng. */
    public record PointForecast(OpenMeteoClient.Location location, Double gridLat, Double gridLon, List<Hour> hours,
                                List<Day> days) {
    }

    /** Một giờ theo đơn vị của nguồn (currentVelocityKmh: km/h). */
    public record Hour(Instant time, Double waveHeight, Double waveDirection, Double wavePeriod, Double windWaveHeight,
                       Double swellWaveHeight, Double swellWaveDirection, Double swellWavePeriod, Double seaSurfaceTemperature,
                       Double currentVelocityKmh, Double currentDirection, Double seaLevel) {
    }

    /** Một ngày ("yyyy-MM-dd" giờ địa phương). */
    public record Day(String date, Double waveHeightMax, Double waveDirectionDominant, Double wavePeriodMax) {
    }
}
