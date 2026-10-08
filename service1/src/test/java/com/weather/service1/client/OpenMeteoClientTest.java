package com.weather.service1.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.exception.OpenMeteoException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenMeteoClientTest {

    private final OpenMeteoClient client = new OpenMeteoClient(RestClient.create(), new ObjectMapper(), new AppProperties());

    private static final String ITEM_HN = """
            {"latitude":20.98,"longitude":105.79,"utc_offset_seconds":25200,"timezone":"Asia/Ho_Chi_Minh",
             "current":{"time":"2026-09-30T17:00","interval":900,"temperature_2m":33.4,"relative_humidity_2m":58,
             "cloud_cover":1,"wind_speed_10m":8.9,"wind_direction_10m":128,"wind_gusts_10m":19.1,"precipitation":0.00,
             "precipitation_probability":0,"weather_code":0,"is_day":1}}""";
    private static final String ITEM_HS = """
            {"latitude":16.48,"longitude":112.28,"utc_offset_seconds":25200,
             "current":{"time":"2026-09-30T17:15","temperature_2m":29.6,"relative_humidity_2m":74,"cloud_cover":63,
             "wind_speed_10m":4.9,"wind_direction_10m":200,"wind_gusts_10m":9.0,"precipitation":0.1,
             "precipitation_probability":20,"weather_code":2,"is_day":0}}""";

    @Test
    void parsesArrayResponse() {
        List<OpenMeteoClient.Location> locations = List.of(
                new OpenMeteoClient.Location("01", 21.0, 105.8), new OpenMeteoClient.Location("20333", 16.5, 112.3));
        List<OpenMeteoClient.CurrentWeather> result = client.parse("[" + ITEM_HN + "," + ITEM_HS + "]", locations);
        assertThat(result).hasSize(2);
        OpenMeteoClient.CurrentWeather hn = result.get(0);
        assertThat(hn.location().id()).isEqualTo("01");
        assertThat(hn.observedAt()).isEqualTo(Instant.parse("2026-09-30T10:00:00Z"));
        assertThat(hn.metrics().temp()).isEqualTo(33.4);
        assertThat(hn.metrics().humidity()).isEqualTo(58.0);
        assertThat(hn.metrics().windDirection()).isEqualTo(128.0);
        assertThat(hn.metrics().precipitationProbability()).isEqualTo(0.0);
        assertThat(hn.metrics().weatherCode()).isZero();
        assertThat(hn.metrics().isDay()).isTrue();
        assertThat(hn.metrics().feelsLike()).isGreaterThan(33.4);
        OpenMeteoClient.CurrentWeather hs = result.get(1);
        assertThat(hs.location().id()).isEqualTo("20333");
        assertThat(hs.observedAt()).isEqualTo(Instant.parse("2026-09-30T10:15:00Z"));
        assertThat(hs.metrics().isDay()).isFalse();
    }

    @Test
    void parsesSingleObjectResponse() {
        List<OpenMeteoClient.CurrentWeather> result = client.parse(ITEM_HN, List.of(new OpenMeteoClient.Location("01", 21.0, 105.8)));
        assertThat(result).hasSize(1);
        assertThat(result.get(0).metrics().cloudCover()).isEqualTo(1.0);
        assertThat(result.get(0).gridLat()).isEqualTo(20.98);
    }

    @Test
    void rejectsErrorAndCountMismatch() {
        assertThatThrownBy(() -> client.parse("{\"error\":true,\"reason\":\"Cannot initialize\"}",
                List.of(new OpenMeteoClient.Location("01", 21.0, 105.8))))
                .isInstanceOf(OpenMeteoException.class).hasMessageContaining("Cannot initialize");
        assertThatThrownBy(() -> client.parse("[" + ITEM_HN + "]", List.of(
                new OpenMeteoClient.Location("01", 21.0, 105.8), new OpenMeteoClient.Location("02", 22.0, 105.8))))
                .isInstanceOf(OpenMeteoException.class);
    }

    @Test
    void usesAtMostTenVariables() {
        assertThat(OpenMeteoClient.CURRENT_VARIABLES).hasSizeLessThanOrEqualTo(10);
        assertThat(OpenMeteoClient.GRID_VARIABLES).hasSize(16).doesNotHaveDuplicates();
    }

    @Test
    void parsesHourlyGridForecastInServiceUnits() {
        String body = """
                {"latitude":21.0,"longitude":105.75,"utc_offset_seconds":25200,"timezone":"Asia/Ho_Chi_Minh",
                 "hourly":{"time":["2026-10-07T15:00","2026-10-07T16:00"],"temperature_2m":[30.1,null],
                  "apparent_temperature":[34.0,33.0],"relative_humidity_2m":[65,70],"dew_point_2m":[22.8,23.0],
                  "precipitation":[0.0,1.2],"precipitation_probability":[10,40],"cloud_cover":[50,80],
                  "wind_speed_10m":[10.8,12.0],"wind_direction_10m":[120,130],"wind_gusts_10m":[25.2,30.0],
                  "pressure_msl":[1006.4,1006.0],"visibility":[24140.0,1500.0],"uv_index":[3.15,0.0],"cape":[850.0,null],
                  "weather_code":[2,95],"is_day":[1,0]}}""";
        List<OpenMeteoClient.PointForecast> result = client.parseHourly(body, List.of(new OpenMeteoClient.Location("01", 21.0, 105.75)));
        assertThat(result).hasSize(1);
        OpenMeteoClient.PointForecast f = result.get(0);
        assertThat(f.location().id()).isEqualTo("01");
        assertThat(f.hours()).hasSize(2);
        OpenMeteoClient.HourlyMetrics h = f.hours().get(0);
        assertThat(h.time()).isEqualTo(Instant.parse("2026-10-07T08:00:00Z"));
        assertThat(h.metrics().temp()).isEqualTo(30.1);
        assertThat(h.metrics().feelsLike()).isEqualTo(34.0);
        assertThat(h.metrics().dewPoint()).isEqualTo(22.8);
        assertThat(h.metrics().pressure()).isEqualTo(1006.4);
        // Tầm nhìn m -> km.
        assertThat(h.metrics().visibility()).isEqualTo(24.14);
        assertThat(h.metrics().uvIndex()).isEqualTo(3.15);
        assertThat(h.metrics().cape()).isEqualTo(850.0);
        assertThat(h.metrics().windGusts()).isEqualTo(25.2);
        assertThat(h.metrics().isDay()).isTrue();
        OpenMeteoClient.HourlyMetrics h2 = f.hours().get(1);
        assertThat(h2.metrics().temp()).isNull();
        assertThat(h2.metrics().cape()).isNull();
        assertThat(h2.metrics().visibility()).isEqualTo(1.5);
        assertThat(h2.metrics().weatherCode()).isEqualTo(95);
        assertThat(h2.metrics().isDay()).isFalse();
    }

    @Test
    void apparentTemperature() {
        assertThat(OpenMeteoClient.apparentTemperature(30.0, 70.0, 0.0)).isBetween(33.0, 37.0);
        assertThat(OpenMeteoClient.apparentTemperature(null, 70.0, 0.0)).isNull();
    }
}
