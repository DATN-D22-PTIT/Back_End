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
    void parsesHourlyArrayResponse() {
        // Rút gọn từ phản hồi thật (POST hourly=...&past_hours=2&forecast_hours=1, 2 điểm).
        String body = """
                [{"latitude":20.984182,"longitude":105.79108,"utc_offset_seconds":25200,"timezone":"Asia/Ho_Chi_Minh",
                  "hourly":{"time":["2026-10-05T13:00","2026-10-05T14:00","2026-10-05T15:00"],
                  "temperature_2m":[24.3,25.0,25.8],"apparent_temperature":[27.0,27.8,28.3],"relative_humidity_2m":[77,74,69],
                  "dew_point_2m":[20.1,20.1,19.7],"precipitation":[0.30,0.20,0.10],"precipitation_probability":[39,27,null],
                  "weather_code":[51,51,51],"wind_speed_10m":[7.5,7.2,8.0],"wind_gusts_10m":[20.2,19.8,21.6],
                  "visibility":[5920.00,7020.00,9680.00]}},
                 {"latitude":10.790861,"longitude":106.71088,"utc_offset_seconds":25200,
                  "hourly":{"time":["2026-10-05T13:00","2026-10-05T14:00","2026-10-05T15:00"],
                  "temperature_2m":[32.6,31.6,26.1],"relative_humidity_2m":[61,64,94],"precipitation":[0.00,0.10,5.10]}}]""";
        List<OpenMeteoClient.HourlySeries> result = client.parseHourly(body, List.of(
                new OpenMeteoClient.Location("01", 21.0, 105.8), new OpenMeteoClient.Location("79", 10.8, 106.7)));
        assertThat(result).hasSize(2);
        OpenMeteoClient.HourlySeries hn = result.get(0);
        assertThat(hn.location().id()).isEqualTo("01");
        assertThat(hn.points()).hasSize(3);
        assertThat(hn.points().get(0).time()).isEqualTo(Instant.parse("2026-10-05T06:00:00Z"));
        var m = hn.points().get(0).metrics();
        assertThat(m.temp()).isEqualTo(24.3);
        assertThat(m.feelsLike()).isEqualTo(27.0);
        assertThat(m.humidity()).isEqualTo(77.0);
        assertThat(m.dewPoint()).isEqualTo(20.1);
        assertThat(m.precipitation()).isEqualTo(0.3);
        assertThat(m.precipitationProbability()).isEqualTo(39.0);
        assertThat(m.weatherCode()).isEqualTo(51);
        assertThat(m.windSpeed()).isEqualTo(7.5);
        assertThat(m.windGusts()).isEqualTo(20.2);
        assertThat(m.visibility()).isEqualTo(5920.0);
        assertThat(hn.points().get(2).metrics().precipitationProbability()).isNull();
        // Biến thiếu trong phản hồi -> null.
        var hcm = result.get(1).points().get(2).metrics();
        assertThat(hcm.precipitation()).isEqualTo(5.1);
        assertThat(hcm.visibility()).isNull();
        assertThat(hcm.weatherCode()).isNull();
        assertThatThrownBy(() -> client.parseHourly("{\"latitude\":21.0}", List.of(new OpenMeteoClient.Location("01", 21.0, 105.8))))
                .isInstanceOf(OpenMeteoException.class).hasMessageContaining("hourly");
    }

    @Test
    void usesAtMostTenVariables() {
        assertThat(OpenMeteoClient.CURRENT_VARIABLES).hasSizeLessThanOrEqualTo(10);
        assertThat(OpenMeteoClient.HOURLY_VARIABLES).hasSize(10);
    }

    @Test
    void apparentTemperature() {
        assertThat(OpenMeteoClient.apparentTemperature(30.0, 70.0, 0.0)).isBetween(33.0, 37.0);
        assertThat(OpenMeteoClient.apparentTemperature(null, 70.0, 0.0)).isNull();
    }
}
