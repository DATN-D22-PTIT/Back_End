package com.weather.simulation.model;

import lombok.Builder;

/**
 * Sáu chỉ số dùng trong mô phỏng (tên trường như metrics của hourly_forecasts / observed_weather_history; trường khác của
 * document bị bỏ qua khi đọc). Thiếu số liệu -> null (không thay bằng 0). Đơn vị: nhiệt độ °C, độ ẩm %, mưa mm/h,
 * gió m/s, áp suất mực biển hPa, mây %. Dùng cho baseline, predictedMetrics / baselineMetrics của simulation_results và DTO.
 */
@Builder(toBuilder = true)
public record MetricValues(
        Double temp,
        Double humidity,
        Double precipitation,
        Double windSpeed,
        Double windDirection,
        Double pressure,
        Double cloudCover) {

    /** Bộ chỉ số rỗng (mọi trường null). */
    public static final MetricValues EMPTY = new MetricValues(null, null, null, null, null, null, null);

    /** Giá trị theo khóa chỉ số (constant/MetricKeys); khóa lạ -> null. */
    public Double get(String key) {
        return switch (key) {
            case "temp" -> temp;
            case "humidity" -> humidity;
            case "precipitation" -> precipitation;
            case "windSpeed" -> windSpeed;
            case "windDirection" -> windDirection;
            case "pressure" -> pressure;
            case "cloudCover" -> cloudCover;
            default -> null;
        };
    }

    /** true nếu mọi chỉ số đều null (tên không theo dạng getter để Jackson không coi là thuộc tính). */
    public boolean allNull() {
        return temp == null && humidity == null && precipitation == null && windSpeed == null
                && windDirection == null && pressure == null && cloudCover == null;
    }
}
