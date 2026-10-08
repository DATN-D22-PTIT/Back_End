package com.weather.service2.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

import java.time.Instant;

/**
 * Chỉ số tổng hợp theo ngày địa phương (app.forecast.timezone), lưu trong {@code metrics} của daily_forecasts (trường mở rộng
 * của METRICS). Ba nhóm:
 * <ul>
 *     <li>Lấy từ daily của Open-Meteo: tempMax/Min/Mean, feelsLikeMax/Min, sunrise, sunset, daylightDuration và
 *     sunshineDuration (s), uvIndexMax, uvIndexClearSkyMax, precipitationSum, rainSum, showersSum (mm), snowfallSum (cm),
 *     precipitationHours (h), precipitationProbability (0..1), windSpeedMax, windGustsMax (m/s), windDirectionDominant (độ),
 *     shortwaveRadiationSum (MJ/m²), et0Sum (mm), weatherCode.</li>
 *     <li>Tính từ số liệu giờ 00:00-24:00 (component/MetricsDerivation): humidityAvg/Min/Max (%), windSpeedAvg (m/s, trung
 *     bình giờ), dewPointMean (°C), pressureMean/Min (hPa, mực biển), cloudCoverMean (%), visibilityMin (m), capeMax (J/kg),
 *     thunderRisk (mức cao nhất trong ngày).</li>
 *     <li>Mặt trăng lúc 12:00 địa phương (util/AstronomyUtils): moonPhase 0..1 (0 trăng mới, 0.5 trăng tròn),
 *     moonIllumination 0..1, moonPhaseKey.</li>
 * </ul>
 * confidence: chưa có nguồn (null).
 */
@Builder(toBuilder = true)
@JsonInclude(JsonInclude.Include.ALWAYS)
public record DailyMetrics(
        Double tempMax,
        Double tempMin,
        Double precipitationProbability,
        Double humidityAvg,
        Double windSpeedAvg,
        Double windDirectionDominant,
        Double uvIndexMax,
        Double precipitationSum,
        Integer weatherCode,
        Double confidence,
        Double tempMean,
        Double feelsLikeMax,
        Double feelsLikeMin,
        Instant sunrise,
        Instant sunset,
        Double daylightDuration,
        Double sunshineDuration,
        Double uvIndexClearSkyMax,
        Double rainSum,
        Double showersSum,
        Double snowfallSum,
        Double precipitationHours,
        Double windSpeedMax,
        Double windGustsMax,
        Double shortwaveRadiationSum,
        Double et0Sum,
        Double humidityMin,
        Double humidityMax,
        Double dewPointMean,
        Double pressureMean,
        Double pressureMin,
        Double cloudCoverMean,
        Double visibilityMin,
        Double capeMax,
        ThunderRisk thunderRisk,
        Double moonPhase,
        Double moonIllumination,
        MoonPhase moonPhaseKey) {
}
