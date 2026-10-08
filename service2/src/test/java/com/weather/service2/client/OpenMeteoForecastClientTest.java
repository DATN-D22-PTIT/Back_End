package com.weather.service2.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service2.config.AppProperties;
import com.weather.service2.model.DailyMetrics;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.support.StubServer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Ánh xạ biến Open-Meteo -> model (không Spring): StubServer trả giá trị riêng cho từng biến. */
class OpenMeteoForecastClientTest {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static StubServer stub;
    private static OpenMeteoForecastClient client;

    @BeforeAll
    static void start() {
        stub = StubServer.start();
        AppProperties props = new AppProperties();
        props.getForecast().setOpenMeteoUrl(stub.baseUrl() + "/om/v1/forecast");
        props.getForecast().setArchiveUrl(stub.baseUrl() + "/om/v1/archive");
        props.getForecast().setRetries(0);
        client = new OpenMeteoForecastClient(RestClient.create(), new ObjectMapper(), props);
    }

    @Test
    void request_du_41_bien_gio_23_bien_ngay_10_ngay_gio_m_s() {
        client.fetchForecast(new OpenMeteoForecastClient.Location("01", 21.0, 105.8));
        assertThat(OpenMeteoForecastClient.HOURLY_VARIABLES).hasSize(41).doesNotHaveDuplicates();
        assertThat(OpenMeteoForecastClient.DAILY_VARIABLES).hasSize(23).doesNotHaveDuplicates()
                .doesNotContain("relative_humidity_2m_mean");
        assertThat(List.of(stub.lastForecastQuery.get("hourly").split(",")))
                .containsExactlyElementsOf(OpenMeteoForecastClient.HOURLY_VARIABLES);
        assertThat(List.of(stub.lastForecastQuery.get("daily").split(",")))
                .containsExactlyElementsOf(OpenMeteoForecastClient.DAILY_VARIABLES);
        assertThat(stub.lastForecastQuery).containsEntry("forecast_days", "10").containsEntry("wind_speed_unit", "ms");
    }

    @Test
    void anh_xa_moi_bien_gio_dung_truong() {
        OpenMeteoForecastClient.Forecast f = client.fetchForecast(new OpenMeteoForecastClient.Location("01", 21.0, 105.8));
        assertThat(f.hourly()).hasSize(240);
        OpenMeteoForecastClient.HourlyPoint p = f.hourly().get(10);
        assertThat(p.time()).isEqualTo(LocalDate.now(VN).atTime(10, 0).atZone(VN).toInstant());
        WeatherMetrics m = p.metrics();
        assertThat(m.temp()).isEqualTo(22.0);
        assertThat(m.feelsLike()).isEqualTo(23.0);
        assertThat(m.humidity()).isEqualTo(70.0);
        assertThat(m.dewPoint()).isEqualTo(17.0);
        assertThat(m.wetBulb()).isEqualTo(17.5);
        assertThat(m.precipitation()).isEqualTo(0.6);
        assertThat(m.rain()).isEqualTo(0.4);
        assertThat(m.showers()).isEqualTo(0.2);
        assertThat(m.snowfall()).isEqualTo(0.0);
        assertThat(m.precipitationProbability()).isEqualTo(0.4);
        assertThat(m.weatherCode()).isEqualTo(61);
        assertThat(m.isDay()).isTrue();
        assertThat(m.pressure()).isEqualTo(1017.0);
        assertThat(m.surfacePressure()).isEqualTo(1010.0);
        assertThat(m.cloudCover()).isEqualTo(50.0);
        assertThat(m.cloudCoverLow()).isEqualTo(30.0);
        assertThat(m.cloudCoverMid()).isEqualTo(20.0);
        assertThat(m.cloudCoverHigh()).isEqualTo(10.0);
        assertThat(m.visibility()).isEqualTo(9000.0);
        assertThat(m.windSpeed()).isEqualTo(4.5);
        assertThat(m.windDirection()).isEqualTo(90.0);
        assertThat(m.windGusts()).isEqualTo(9.0);
        assertThat(m.windSpeed100m()).isEqualTo(6.5);
        assertThat(m.windDirection100m()).isEqualTo(95.0);
        assertThat(m.cape()).isEqualTo(2000.0);
        assertThat(m.liftedIndex()).isEqualTo(-1.0);
        assertThat(m.convectiveInhibition()).isEqualTo(12.0);
        assertThat(m.freezingLevelHeight()).isEqualTo(4800.0);
        assertThat(m.boundaryLayerHeight()).isEqualTo(650.0);
        assertThat(m.precipitableWater()).isEqualTo(45.5);
        assertThat(m.uvIndex()).isEqualTo(4.0);
        assertThat(m.uvIndexClearSky()).isEqualTo(5.0);
        assertThat(m.sunshineDuration()).isEqualTo(1800.0);
        assertThat(m.shortwaveRadiation()).isEqualTo(300.0);
        assertThat(m.directRadiation()).isEqualTo(200.0);
        assertThat(m.diffuseRadiation()).isEqualTo(100.0);
        assertThat(m.et0()).isEqualTo(0.15);
        assertThat(m.vapourPressureDeficit()).isEqualTo(0.8);
        assertThat(m.soilTemperature()).isEqualTo(26.5);
        assertThat(m.soilMoisture()).isEqualTo(0.31);
        assertThat(m.soilMoistureDeep()).isEqualTo(0.33);
        // Chỉ số tính thêm chưa có ở tầng client.
        assertThat(m.cloudBase()).isNull();
        assertThat(m.thunderRisk()).isNull();
    }

    @Test
    void anh_xa_bien_ngay_va_gio_mat_troi() {
        OpenMeteoForecastClient.Forecast f = client.fetchForecast(new OpenMeteoForecastClient.Location("01", 21.0, 105.8));
        assertThat(f.daily()).hasSize(10);
        LocalDate tomorrow = LocalDate.now(VN).plusDays(1);
        OpenMeteoForecastClient.DailyPoint p = f.daily().get(1);
        assertThat(p.date()).isEqualTo(tomorrow.toString());
        DailyMetrics d = p.metrics();
        assertThat(d.tempMax()).isEqualTo(31.0);
        assertThat(d.tempMin()).isEqualTo(19.0);
        assertThat(d.tempMean()).isEqualTo(25.0);
        assertThat(d.feelsLikeMax()).isEqualTo(33.0);
        assertThat(d.feelsLikeMin()).isEqualTo(22.0);
        assertThat(d.sunrise()).isEqualTo(tomorrow.atTime(5, 49).atZone(VN).toInstant());
        assertThat(d.sunset()).isEqualTo(tomorrow.atTime(17, 39).atZone(VN).toInstant());
        assertThat(d.daylightDuration()).isEqualTo(42608.75);
        assertThat(d.sunshineDuration()).isEqualTo(30000.0);
        assertThat(d.uvIndexMax()).isEqualTo(7.0);
        assertThat(d.uvIndexClearSkyMax()).isEqualTo(8.0);
        assertThat(d.precipitationSum()).isEqualTo(3.0);
        assertThat(d.rainSum()).isEqualTo(2.0);
        assertThat(d.showersSum()).isEqualTo(1.0);
        assertThat(d.snowfallSum()).isEqualTo(0.0);
        assertThat(d.precipitationHours()).isEqualTo(5.0);
        assertThat(d.precipitationProbability()).isEqualTo(0.55);
        assertThat(d.windSpeedMax()).isEqualTo(8.0);
        assertThat(d.windGustsMax()).isEqualTo(12.5);
        assertThat(d.windDirectionDominant()).isEqualTo(80.0);
        assertThat(d.shortwaveRadiationSum()).isEqualTo(18.5);
        assertThat(d.et0Sum()).isEqualTo(3.6);
        assertThat(d.weatherCode()).isEqualTo(61);
        // Tính từ số liệu giờ ở tầng nạp (MetricsDerivation), client để null.
        assertThat(d.humidityAvg()).isNull();
        assertThat(d.windSpeedAvg()).isNull();
    }

    @Test
    void archive_chi_lay_bien_archive_ho_tro_pressure_la_muc_bien() {
        LocalDate day = LocalDate.now(VN).minusDays(1);
        List<OpenMeteoForecastClient.HourlyPoint> points =
                client.fetchArchive(new OpenMeteoForecastClient.Location("01", 21.0, 105.8), day, day);
        assertThat(List.of(stub.lastArchiveQuery.get("hourly").split(",")))
                .containsExactlyElementsOf(OpenMeteoForecastClient.ARCHIVE_VARIABLES)
                .doesNotContain("visibility", "uv_index", "precipitation_probability");
        assertThat(points).hasSize(24);
        WeatherMetrics m = points.get(0).metrics();
        assertThat(points.get(0).time()).isEqualTo(Instant.from(day.atStartOfDay(VN)));
        assertThat(m.pressure()).isEqualTo(1011.0);
        assertThat(m.surfacePressure()).isEqualTo(1008.0);
        assertThat(m.dewPoint()).isEqualTo(20.0);
        assertThat(m.rain()).isEqualTo(0.7);
        assertThat(m.showers()).isEqualTo(0.3);
        assertThat(m.cloudCoverLow()).isEqualTo(40.0);
        assertThat(m.windGusts()).isEqualTo(7.0);
        assertThat(m.shortwaveRadiation()).isEqualTo(250.0);
        assertThat(m.et0()).isEqualTo(0.12);
        assertThat(m.visibility()).isNull();
        assertThat(m.cape()).isNull();
    }
}
