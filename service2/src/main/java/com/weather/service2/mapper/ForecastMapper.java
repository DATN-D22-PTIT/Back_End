package com.weather.service2.mapper;

import com.weather.service2.component.ConditionCatalog;
import com.weather.service2.dto.response.CompareYesterdayResponse;
import com.weather.service2.dto.response.DailyForecastResponse;
import com.weather.service2.dto.response.ForecastMeta;
import com.weather.service2.dto.response.HourlyForecastResponse;
import com.weather.service2.model.CompareSnapshot;
import com.weather.service2.model.DailyForecastSnapshot;
import com.weather.service2.model.DailyMetrics;
import com.weather.service2.model.HourlyForecastSnapshot;
import com.weather.service2.model.WeatherMetrics;
import com.weather.service2.util.AstronomyUtils;
import com.weather.service2.util.TimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** Chuyển ảnh chụp dự báo (cache) sang DTO response, dịch trạng thái thời tiết theo Accept-Language. */
@Component
@RequiredArgsConstructor
public class ForecastMapper {

    /** Chỉ số rỗng thay cho mốc thiếu metrics (mọi trường null). */
    private static final WeatherMetrics NO_METRICS = WeatherMetrics.builder().build();
    private static final DailyMetrics NO_DAILY_METRICS = DailyMetrics.builder().build();

    private final ConditionCatalog conditions;

    public HourlyForecastResponse toHourly(HourlyForecastSnapshot snap, List<HourlyForecastSnapshot.Entry> entries,
                                           Instant currentHour, ZoneId zone, ForecastMeta meta) {
        List<HourlyForecastResponse.HourlyItem> items = new ArrayList<>(entries.size());
        for (HourlyForecastSnapshot.Entry e : entries) {
            items.add(toHourlyItem(e, currentHour, zone));
        }
        return new HourlyForecastResponse(snap.locationId(), snap.timezone(),
                TimeUtils.iso(snap.generatedAt(), zone), null, snap.source(), items, meta);
    }

    private HourlyForecastResponse.HourlyItem toHourlyItem(HourlyForecastSnapshot.Entry e, Instant currentHour,
                                                           ZoneId zone) {
        WeatherMetrics m = e.metrics() == null ? NO_METRICS : e.metrics();
        return new HourlyForecastResponse.HourlyItem(
                TimeUtils.iso(e.time(), zone),
                m.temp(),
                m.feelsLike(),
                m.humidity(),
                m.precipitation(),
                m.precipitationProbability(),
                m.cloudCover(),
                m.windSpeed(),
                m.windDirection(),
                m.pressure(),
                m.uvIndex(),
                m.visibility(),
                conditions.resolve(m.weatherCode()),
                e.time() != null && e.time().equals(currentHour),
                m.isDay(),
                m.dewPoint(),
                m.wetBulb(),
                m.rain(),
                m.showers(),
                m.snowfall(),
                m.surfacePressure(),
                m.cloudCoverLow(),
                m.cloudCoverMid(),
                m.cloudCoverHigh(),
                m.cloudBase(),
                m.windGusts(),
                m.windSpeed100m(),
                m.windDirection100m(),
                m.cape(),
                m.liftedIndex(),
                m.convectiveInhibition(),
                m.freezingLevelHeight(),
                m.boundaryLayerHeight(),
                m.precipitableWater(),
                m.uvIndexClearSky(),
                m.sunshineDuration(),
                m.shortwaveRadiation(),
                m.directRadiation(),
                m.diffuseRadiation(),
                m.et0(),
                m.vapourPressureDeficit(),
                m.soilTemperature(),
                m.soilMoisture(),
                m.soilMoistureDeep());
    }

    public DailyForecastResponse toDaily(DailyForecastSnapshot snap, List<DailyForecastResponse.DailyItem> items,
                                         ZoneId zone, ForecastMeta meta) {
        return new DailyForecastResponse(snap.locationId(), TimeUtils.iso(snap.generatedAt(), zone),
                null, snap.source(), items, meta);
    }

    /**
     * Một ngày của ảnh chụp -> DailyItem. {@code weatherCode} (trạng thái đại diện 06-18 giờ) và {@code windDirection}
     * (trung bình vector theo giờ) do service tính từ ảnh chụp giờ rồi truyền vào. {@code centroid} (tâm địa điểm, có thể
     * null) dùng tính giờ trăng mọc / lặn.
     */
    public DailyForecastResponse.DailyItem toDailyItem(DailyForecastSnapshot.Entry e, Integer weatherCode,
                                                       Double windDirection, ZoneId zone, GeoJsonPoint centroid) {
        DailyMetrics m = e.metrics() == null ? NO_DAILY_METRICS : e.metrics();
        Instant[] riseSet = centroid == null || e.date() == null
                ? new Instant[]{null, null}
                : AstronomyUtils.moonRiseSet(LocalDate.parse(e.date()), zone, centroid.getY(), centroid.getX());
        boolean noMoon = m.moonPhase() == null && m.moonIllumination() == null && m.moonPhaseKey() == null
                && riseSet[0] == null && riseSet[1] == null;
        DailyForecastResponse.Moon moon = noMoon
                ? null
                : new DailyForecastResponse.Moon(m.moonPhase(), m.moonIllumination(),
                m.moonPhaseKey() == null ? null : m.moonPhaseKey().name(),
                TimeUtils.iso(riseSet[0], zone), TimeUtils.iso(riseSet[1], zone));
        return new DailyForecastResponse.DailyItem(
                e.date(),
                conditions.resolve(weatherCode),
                m.tempMax(),
                m.tempMin(),
                m.precipitationProbability(),
                m.humidityAvg(),
                m.windSpeedAvg(),
                windDirection,
                m.confidence(),
                m.tempMean(),
                m.feelsLikeMax(),
                m.feelsLikeMin(),
                m.precipitationSum(),
                m.rainSum(),
                m.showersSum(),
                m.snowfallSum(),
                m.precipitationHours(),
                m.windSpeedMax(),
                m.windGustsMax(),
                m.uvIndexMax(),
                m.uvIndexClearSkyMax(),
                TimeUtils.iso(m.sunrise(), zone),
                TimeUtils.iso(m.sunset(), zone),
                m.daylightDuration(),
                m.sunshineDuration(),
                m.shortwaveRadiationSum(),
                m.et0Sum(),
                m.humidityMin(),
                m.humidityMax(),
                m.dewPointMean(),
                m.pressureMean(),
                m.pressureMin(),
                m.cloudCoverMean(),
                m.visibilityMin(),
                m.capeMax(),
                moon);
    }

    public CompareYesterdayResponse toCompare(CompareSnapshot snap, ForecastMeta meta) {
        List<CompareYesterdayResponse.MetricComparison> metrics = snap.metrics() == null ? List.of()
                : snap.metrics().stream()
                .map(m -> new CompareYesterdayResponse.MetricComparison(m.metric(), m.unit(), m.yesterday(),
                        m.today(), m.delta(), m.trend()))
                .toList();
        return new CompareYesterdayResponse(snap.locationId(), snap.yesterdayDate(), snap.todayDate(),
                snap.todayBasis(), snap.available(), snap.stationDistanceKm(), metrics, meta);
    }
}
