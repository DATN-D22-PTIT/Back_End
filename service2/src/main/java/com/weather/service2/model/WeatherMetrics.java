package com.weather.service2.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

/**
 * Bộ chỉ số thời tiết theo giờ nhúng trong document (khớp object {@code metrics} của validator weather_db; validator cho phép
 * trường thêm). Dùng cho hourly_forecasts, observed_weather_history và ảnh chụp cache. Chỉ số thiếu -> null (không thay bằng 0).
 * <p>
 * Đơn vị: nhiệt độ °C; độ ẩm, mây %; gió m/s, hướng độ (hướng gió thổi TỪ); mưa / mưa rào mm, tuyết cm; xác suất mưa 0..1;
 * áp suất hPa ({@code pressure} = áp suất mực biển pressure_msl từ phiên bản 2, {@code surfacePressure} = áp suất mặt đất);
 * tầm nhìn, độ cao m; CAPE / CIN J/kg; nước có thể giáng mm (= kg/m²); thời gian nắng s (trong giờ); bức xạ W/m²;
 * ET0 mm; VPD kPa; độ ẩm đất m³/m³.
 * <p>
 * {@code cloudBase}, {@code thunderRisk} tính thêm khi nạp (component/MetricsDerivation), không lấy từ API.
 */
@Builder(toBuilder = true)
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WeatherMetrics(
        Double temp,
        Double feelsLike,
        Double humidity,
        Double cloudCover,
        Double windSpeed,
        Double windDirection,
        Double windGusts,
        Double precipitation,
        /** Mưa diện rộng (biến rain, không gồm mưa rào). */
        Double rain,
        Double precipitationProbability,
        /** Áp suất mực biển (pressure_msl), hPa. */
        Double pressure,
        Double uvIndex,
        Double visibility,
        Integer weatherCode,
        Boolean isDay,
        Double dewPoint,
        Double wetBulb,
        Double showers,
        Double snowfall,
        Double surfacePressure,
        Double cloudCoverLow,
        Double cloudCoverMid,
        Double cloudCoverHigh,
        Double windSpeed100m,
        Double windDirection100m,
        Double cape,
        Double liftedIndex,
        Double convectiveInhibition,
        Double freezingLevelHeight,
        Double boundaryLayerHeight,
        /** Tổng hơi nước cột khí quyển (total_column_integrated_water_vapour), mm. */
        Double precipitableWater,
        Double uvIndexClearSky,
        Double sunshineDuration,
        Double shortwaveRadiation,
        Double directRadiation,
        Double diffuseRadiation,
        /** Bốc thoát hơi tham chiếu FAO-56 (et0_fao_evapotranspiration), mm/giờ. */
        Double et0,
        Double vapourPressureDeficit,
        /** Nhiệt độ mặt đất (0 cm). */
        Double soilTemperature,
        /** Độ ẩm đất 0-1 cm. */
        Double soilMoisture,
        /** Độ ẩm đất 1-3 cm. */
        Double soilMoistureDeep,
        /** Độ cao chân mây ước tính, m. */
        Double cloudBase,
        ThunderRisk thunderRisk) {
}
