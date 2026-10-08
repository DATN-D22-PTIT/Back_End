package com.weather.service1.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service1.config.AppProperties;
import com.weather.service1.exception.OpenMeteoException;
import com.weather.service1.mapper.AirQualityMapper;
import com.weather.service1.model.AirQualityPoint;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phân tích phản hồi Open-Meteo Air Quality theo đúng hình dạng thật (lấy từ API ngày 2026-10-06 tại Hà Nội, rút gọn còn 3 giờ;
 * giờ cuối toàn null như các giờ ngoài khung dự báo CAMS) và chuyển sang {@link AirQualityPoint}.
 */
class AirQualityClientTest {

    private final AirQualityClient client = new AirQualityClient(RestClient.create(), new ObjectMapper(), new AppProperties());
    private final AirQualityMapper mapper = new AirQualityMapper();

    private static final String REAL = """
            {"latitude":21.0,"longitude":105.899994,"generationtime_ms":0.738,"utc_offset_seconds":25200,
             "timezone":"Asia/Ho_Chi_Minh","timezone_abbreviation":"GMT+7","elevation":19.0,
             "hourly_units":{"time":"iso8601","us_aqi":"USAQI","us_aqi_pm2_5":"USAQI","us_aqi_pm10":"USAQI",
               "us_aqi_ozone":"USAQI","us_aqi_nitrogen_dioxide":"USAQI","us_aqi_sulphur_dioxide":"USAQI",
               "us_aqi_carbon_monoxide":"USAQI","pm2_5":"μg/m³","pm10":"μg/m³","ozone":"μg/m³","nitrogen_dioxide":"μg/m³",
               "sulphur_dioxide":"μg/m³","carbon_monoxide":"μg/m³","dust":"μg/m³","uv_index":""},
             "hourly":{"time":["2026-10-06T08:00","2026-10-06T09:00","2026-10-11T00:00"],
               "us_aqi":[58,59,null],"us_aqi_pm2_5":[58,59,null],"us_aqi_pm10":[12,13,null],"us_aqi_ozone":[26,61,null],
               "us_aqi_nitrogen_dioxide":[8,5,null],"us_aqi_sulphur_dioxide":[7,6,null],"us_aqi_carbon_monoxide":[5,5,null],
               "pm2_5":[19.2,16.5,null],"pm10":[21.4,19.8,null],"ozone":[60.0,82.0,null],"nitrogen_dioxide":[16.1,10.0,null],
               "sulphur_dioxide":[12.7,11.2,null],"carbon_monoxide":[609.0,469.0,null],"dust":[5.0,7.0,null],
               "uv_index":[1.8,4.35,null]}}""";

    @Test
    void parsesRealHourlyResponse() {
        AirQualityClient.AirQualityForecast f = client.parse(REAL);
        assertThat(f.gridLat()).isEqualTo(21.0);
        assertThat(f.hours()).hasSize(3);
        AirQualityClient.Hour first = f.hours().get(0);
        // 08:00 giờ VN = 01:00 UTC.
        assertThat(first.time()).isEqualTo(Instant.parse("2026-10-06T01:00:00Z"));
        assertThat(first.usAqi()).isEqualTo(58.0);
        assertThat(first.subIndices()).containsExactly(58.0, 12.0, 26.0, 8.0, 7.0, 5.0);
        assertThat(first.pm25()).isEqualTo(19.2);
        assertThat(first.carbonMonoxide()).isEqualTo(609.0);
        assertThat(first.uvIndex()).isEqualTo(1.8);
        assertThat(f.hours().get(2).usAqi()).isNull();
        assertThat(f.hours().get(2).subIndices()).containsOnlyNulls();

        AirQualityPoint p0 = mapper.toPoint(first);
        assertThat(p0.aqi()).isEqualTo(58);
        assertThat(p0.dominantPollutant()).isEqualTo("pm2_5");
        assertThat(p0.o3()).isEqualTo(60.0);
        assertThat(p0.no2()).isEqualTo(16.1);
        assertThat(p0.so2()).isEqualTo(12.7);
        assertThat(p0.dust()).isEqualTo(5.0);
        // 09:00: chỉ số O₃ (61) vượt PM2.5 (59).
        assertThat(mapper.toPoint(f.hours().get(1)).dominantPollutant()).isEqualTo("ozone");
        AirQualityPoint empty = mapper.toPoint(f.hours().get(2));
        assertThat(empty.hasData()).isFalse();
        assertThat(empty.dominantPollutant()).isNull();
    }

    @Test
    void missingVariablesAreNull() {
        AirQualityClient.AirQualityForecast f = client.parse("""
                {"latitude":10.8,"longitude":106.7,"utc_offset_seconds":25200,
                 "hourly":{"time":["2026-10-06T08:00"],"us_aqi":[42]}}""");
        AirQualityClient.Hour h = f.hours().get(0);
        assertThat(h.usAqi()).isEqualTo(42.0);
        assertThat(h.pm25()).isNull();
        assertThat(h.subIndices()).hasSize(AirQualityClient.POLLUTANTS.size()).containsOnlyNulls();
        assertThat(mapper.toPoint(h).dominantPollutant()).isNull();
    }

    @Test
    void rejectsErrorAndEmptyResponses() {
        for (String body : Arrays.asList("not json", "[]", "{\"error\":true,\"reason\":\"Latitude must be in range\"}",
                "{\"hourly\":{\"time\":[]}}", "{\"latitude\":1}")) {
            assertThatThrownBy(() -> client.parse(body)).isInstanceOf(OpenMeteoException.class);
        }
    }
}
