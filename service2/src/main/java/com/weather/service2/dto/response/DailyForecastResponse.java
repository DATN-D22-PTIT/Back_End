package com.weather.service2.dto.response;

import java.util.List;

/**
 * UC2.4: dự báo 7 hoặc 10 ngày. Đơn vị: °C, %, m/s, mm (mưa), cm (tuyết), h (precipitationHours), s (daylightDuration,
 * sunshineDuration), MJ/m² (bức xạ ngày), hPa (mực biển), m (tầm nhìn), J/kg; xác suất 0..1; sunrise / sunset ISO-8601 kèm
 * offset. Chỉ số thiếu -> null.
 */
public record DailyForecastResponse(
        String locationId,
        String generatedAt,
        String modelVersionId,
        String source,
        List<DailyItem> items,
        ForecastMeta meta) {

    public record DailyItem(
            String date,
            ConditionRef condition,
            Double tempMax,
            Double tempMin,
            Double precipitationProbability,
            /** Trung bình độ ẩm giờ trong ngày địa phương. */
            Double humidityAvg,
            /** Trung bình tốc độ gió giờ trong ngày (gió lớn nhất: windSpeedMax). */
            Double windSpeedAvg,
            Double windDirectionDominant,
            Double confidence,
            Double tempMean,
            Double feelsLikeMax,
            Double feelsLikeMin,
            Double precipitationSum,
            Double rainSum,
            Double showersSum,
            Double snowfallSum,
            Double precipitationHours,
            Double windSpeedMax,
            Double windGustsMax,
            Double uvIndexMax,
            Double uvIndexClearSkyMax,
            String sunrise,
            String sunset,
            Double daylightDuration,
            Double sunshineDuration,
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
            /** Mức nguy cơ dông cao nhất trong ngày (NONE | LOW | MODERATE | HIGH | VERY_HIGH). */
            String thunderRisk,
            Moon moon) {
    }

    /**
     * Mặt Trăng lúc 12:00 địa phương: phase 0..1 (0 trăng mới, 0.5 trăng tròn), illumination 0..1,
     * key NEW | WAXING_CRESCENT | FIRST_QUARTER | WAXING_GIBBOUS | FULL | WANING_GIBBOUS | LAST_QUARTER | WANING_CRESCENT.
     */
    public record Moon(Double phase, Double illumination, String key) {
    }
}
