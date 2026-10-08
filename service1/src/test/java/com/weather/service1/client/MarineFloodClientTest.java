package com.weather.service1.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.exception.OpenMeteoException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Phân tích phản hồi Open-Meteo Marine / Flood (mẫu rút gọn từ phản hồi live 07/10/2026). */
class MarineFloodClientTest {

    private final MarineClient marine = new MarineClient(RestClient.create(), new ObjectMapper(), new AppProperties());
    private final FloodClient flood = new FloodClient(RestClient.create(), new ObjectMapper(), new AppProperties());

    private static final String MARINE_ITEM = """
            {"latitude":10.291664,"longitude":107.20836,"utc_offset_seconds":25200,"timezone":"Asia/Ho_Chi_Minh",
             "hourly_units":{"ocean_current_velocity":"km/h"},
             "hourly":{"time":["2026-10-07T09:00","2026-10-07T10:00"],"wave_height":[0.24,null],"wave_direction":[95,96],
              "wave_period":[4.05,4.10],"wind_wave_height":[0.00,0.00],"swell_wave_height":[0.22,0.22],
              "swell_wave_direction":[89,90],"swell_wave_period":[3.45,3.45],"sea_surface_temperature":[30.7,30.8],
              "ocean_current_velocity":[1.1,1.2],"ocean_current_direction":[171,153],"sea_level_height_msl":[1.37,1.40]},
             "daily":{"time":["2026-10-07","2026-10-08"],"wave_height_max":[0.24,0.32],"wave_direction_dominant":[107,192],
              "wave_period_max":[4.40,5.75]}}""";

    @Test
    void parsesMarineHourlyAndDaily() {
        List<MarineClient.PointForecast> result = marine.parse("[" + MARINE_ITEM + "," + MARINE_ITEM + "]", List.of(
                new OpenMeteoClient.Location("coast-79", 10.25, 107.2), new OpenMeteoClient.Location("con-dao", 8.55, 106.75)));
        assertThat(result).hasSize(2);
        MarineClient.PointForecast f = result.get(0);
        assertThat(f.location().id()).isEqualTo("coast-79");
        assertThat(f.gridLat()).isEqualTo(10.291664);
        assertThat(f.hours()).hasSize(2);
        MarineClient.Hour h = f.hours().get(0);
        assertThat(h.time()).isEqualTo(Instant.parse("2026-10-07T02:00:00Z"));
        assertThat(h.waveHeight()).isEqualTo(0.24);
        assertThat(h.currentVelocityKmh()).isEqualTo(1.1);
        assertThat(h.seaLevel()).isEqualTo(1.37);
        // null = thiếu số liệu, không thay bằng 0.
        assertThat(f.hours().get(1).waveHeight()).isNull();
        assertThat(f.days()).extracting(MarineClient.Day::date).containsExactly("2026-10-07", "2026-10-08");
        assertThat(f.days().get(1).waveDirectionDominant()).isEqualTo(192.0);
        assertThatThrownBy(() -> marine.parse(MARINE_ITEM, List.of(new OpenMeteoClient.Location("a", 1, 1),
                new OpenMeteoClient.Location("b", 2, 2)))).isInstanceOf(OpenMeteoException.class);
        assertThat(MarineClient.HOURLY_VARIABLES.size() + MarineClient.DAILY_VARIABLES.size()).isEqualTo(14);
    }

    @Test
    void parsesFloodDaily() {
        String body = """
                {"latitude":21.025002,"longitude":105.875,"utc_offset_seconds":25200,
                 "daily_units":{"river_discharge":"m³/s"},
                 "daily":{"time":["2026-09-30","2026-10-08"],"river_discharge":[0.85,1.88],
                  "river_discharge_max":[null,1.9],"river_discharge_min":[null,1.88]}}""";
        List<FloodClient.StationDaily> result = flood.parse(body, List.of(new OpenMeteoClient.Location("hong", 21.05, 105.86)));
        assertThat(result).hasSize(1);
        FloodClient.StationDaily d = result.get(0);
        assertThat(d.gridLat()).isEqualTo(21.025002);
        assertThat(d.days()).hasSize(2);
        assertThat(d.days().get(0).date()).isEqualTo(LocalDate.of(2026, 9, 30));
        assertThat(d.days().get(0).discharge()).isEqualTo(0.85);
        assertThat(d.days().get(0).max()).isNull();
        assertThat(d.days().get(1).max()).isEqualTo(1.9);
        assertThatThrownBy(() -> flood.parse("{\"error\":true,\"reason\":\"Latitude must be in range\"}",
                List.of(new OpenMeteoClient.Location("x", 99, 0))))
                .isInstanceOf(OpenMeteoException.class).hasMessageContaining("Latitude must be in range");
        assertThat(FloodClient.DAILY_VARIABLES).hasSize(3);
    }
}
