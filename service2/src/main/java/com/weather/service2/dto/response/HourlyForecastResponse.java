package com.weather.service2.dto.response;

import java.util.List;

/**
 * UC2.3: dự báo theo giờ trong ngày. Đơn vị như model/WeatherMetrics: °C, %, m/s, hướng độ (gió thổi từ), mm (mưa), cm (tuyết),
 * xác suất 0..1, hPa ({@code pressure} = mực biển), m (tầm nhìn, độ cao), J/kg, kPa, W/m², m³/m³; sunshineDuration giây trong giờ.
 * Chỉ số thiếu -> null.
 */
public record HourlyForecastResponse(
        String locationId,
        String timezone,
        String generatedAt,
        String modelVersionId,
        String source,
        List<HourlyItem> items,
        ForecastMeta meta) {

    public record HourlyItem(
            String time,
            Double temperature,
            Double feelsLike,
            Double humidity,
            /** Tổng giáng thủy (mưa + mưa rào + tuyết quy nước), mm. */
            Double precipitationMm,
            Double precipitationProbability,
            Double cloudCover,
            Double windSpeed,
            Double windDirection,
            /** Áp suất mực biển (pressure_msl), hPa. */
            Double pressure,
            Double uvIndex,
            Double visibility,
            ConditionRef condition,
            boolean isCurrent,
            Boolean isDay,
            Double dewPoint,
            Double wetBulb,
            /** Mưa diện rộng (không gồm mưa rào), mm. */
            Double rainMm,
            Double showersMm,
            Double snowfallCm,
            Double surfacePressure,
            Double cloudCoverLow,
            Double cloudCoverMid,
            Double cloudCoverHigh,
            /** Độ cao chân mây ước tính = 125 × (nhiệt độ − điểm sương), m. */
            Double cloudBase,
            Double windGusts,
            Double windSpeed100m,
            Double windDirection100m,
            Double cape,
            Double liftedIndex,
            Double convectiveInhibition,
            /** NONE | LOW | MODERATE | HIGH | VERY_HIGH; null khi thiếu số liệu. */
            String thunderRisk,
            Double freezingLevelHeight,
            Double boundaryLayerHeight,
            /** Tổng hơi nước cột khí quyển, mm. */
            Double precipitableWater,
            Double uvIndexClearSky,
            Double sunshineDuration,
            Double shortwaveRadiation,
            Double directRadiation,
            Double diffuseRadiation,
            /** Bốc thoát hơi tham chiếu FAO-56, mm. */
            Double et0,
            Double vapourPressureDeficit,
            Double soilTemperature,
            Double soilMoisture,
            Double soilMoistureDeep) {
    }
}
