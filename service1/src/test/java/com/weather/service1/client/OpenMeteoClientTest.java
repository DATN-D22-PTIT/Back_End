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
    }

    @Test
    void apparentTemperature() {
        assertThat(OpenMeteoClient.apparentTemperature(30.0, 70.0, 0.0)).isBetween(33.0, 37.0);
        assertThat(OpenMeteoClient.apparentTemperature(null, 70.0, 0.0)).isNull();
    }
}
