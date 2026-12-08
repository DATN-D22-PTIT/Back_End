package com.weather.service1.component;

import com.weather.service1.constant.WeatherLayers;
import com.weather.service1.dto.response.LayerConfigResponse;
import com.weather.service1.mapper.WeatherLayerConfigMapper;
import com.weather.service1.model.WeatherLayerConfig;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Bộ 12 lớp thời tiết mặc định (thang màu trùng với database/mongodb/03_seed_weather_db.js): seeder thêm vào
 * weather_layer_configs khi còn thiếu, LayerConfigService dùng khi DB trống, lỗi hoặc thiếu lớp mặc định.
 * displayName là dữ liệu seed (tên hiển thị được dịch qua khóa map.layer.&lt;key&gt;.label).
 */
@Component
public class DefaultLayerCatalog {

    private final List<LayerConfigResponse> layers;

    public DefaultLayerCatalog(WeatherLayerConfigMapper layerConfigMapper) {
        this.layers = models(null).stream().map(m -> layerConfigMapper.toResponse(m, null)).toList();
    }

    /** Bản ghi mặc định (active = true) để seed; mỗi lần gọi tạo bản ghi mới. */
    public List<WeatherLayerConfig> models(Instant updatedAt) {
        return List.of(
                layer(WeatherLayers.TEMP, "Nhiệt độ", "°C", "temp",
                        stops(-10, "#3b82f6", 0, "#22d3ee", 15, "#4ade80", 25, "#facc15", 32, "#f97316", 45, "#dc2626"),
                        List.of(-10.0, 0.0, 15.0, 30.0, 45.0), 1, updatedAt),
                layer(WeatherLayers.CLOUD, "Mây", "%", "cloudCover",
                        stops(0, "#e0f2fe", 40, "#a5b4c8", 100, "#475569"),
                        List.of(0.0, 25.0, 50.0, 75.0, 100.0), 2, updatedAt),
                layer(WeatherLayers.WIND, "Gió", "km/h", "windSpeed",
                        stops(0, "#d1fae5", 10, "#34d399", 20, "#0ea5e9", 30, "#6366f1", 50, "#a21caf"),
                        List.of(0.0, 10.0, 20.0, 30.0, 50.0), 3, updatedAt),
                layer(WeatherLayers.RAIN, "Mưa", "mm", "precipitation",
                        stops(0, "#eef2f7", 1, "#bae6fd", 5, "#38bdf8", 15, "#2563eb", 30, "#7c3aed", 50, "#be185d"),
                        List.of(0.0, 5.0, 15.0, 30.0, 50.0), 4, updatedAt),
                // Độ ẩm: thấp (vàng nâu) -> cao (xanh lam); mốc màu chỉ để hiển thị, không phải ngưỡng phân loại.
                layer(WeatherLayers.HUMIDITY, "Độ ẩm", "%", "humidity",
                        stops(0, "#fef3c7", 30, "#fde68a", 50, "#a7f3d0", 70, "#5eead4", 90, "#38bdf8", 100, "#1d4ed8"),
                        List.of(0.0, 25.0, 50.0, 75.0, 100.0), 5, updatedAt),
                // Khí áp mực biển: thấp (áp thấp / bão, tím - lam) -> 1013 hPa chuẩn (xám nhạt) -> cao (không khí lạnh, cam - đỏ).
                layer(WeatherLayers.PRESSURE, "Khí áp", "hPa", "pressure",
                        stops(980, "#7c3aed", 995, "#3b82f6", 1005, "#67e8f9", 1013, "#e5e7eb", 1020, "#fbbf24", 1030, "#ef4444"),
                        List.of(980.0, 1000.0, 1013.0, 1030.0), 6, updatedAt),
                // Tầm nhìn: < 1 km xám đậm (ngưỡng sương mù của WMO, cảnh báo FOG), xa hơn nhạt dần; các mốc khác chỉ để hiển thị.
                layer(WeatherLayers.VISIBILITY, "Tầm nhìn", "km", "visibility",
                        stops(0, "#4b5563", 1, "#9ca3af", 4, "#cbd5e1", 10, "#bae6fd", 20, "#e0f2fe"),
                        List.of(0.0, 4.0, 10.0, 20.0), 7, updatedAt),
                // UV: thang màu WHO (0-2 thấp xanh lá, 3-5 trung bình vàng, 6-7 cao cam, 8-10 rất cao đỏ, 11+ cực cao tím).
                layer(WeatherLayers.UV, "Chỉ số UV", "UV", "uvIndex",
                        stops(0, "#4ade80", 3, "#facc15", 6, "#f97316", 8, "#ef4444", 11, "#a855f7"),
                        List.of(0.0, 3.0, 6.0, 8.0, 11.0), 8, updatedAt),
                // Điểm sương: thang màu lạnh -> nóng, mốc màu chỉ để hiển thị (không phân loại cảm giác).
                layer(WeatherLayers.DEW_POINT, "Điểm sương", "°C", "dewPoint",
                        stops(-5, "#93c5fd", 10, "#a7f3d0", 18, "#facc15", 22, "#fb923c", 25, "#ef4444", 28, "#9f1239"),
                        List.of(0.0, 10.0, 18.0, 24.0, 28.0), 9, updatedAt),
                // Gió giật: thang màu, mốc chỉ để hiển thị (cấp Beaufort tính theo bảng Met Office ở BeaufortUtils).
                layer(WeatherLayers.GUSTS, "Gió giật", "km/h", "windGusts",
                        stops(0, "#d1fae5", 20, "#34d399", 39, "#0ea5e9", 62, "#6366f1", 89, "#a21caf", 118, "#be123c"),
                        List.of(0.0, 20.0, 39.0, 62.0, 89.0, 118.0), 10, updatedAt),
                // CAPE (J/kg, năng lượng đối lưu khả dụng): thang màu chỉ để hiển thị, không phân mức (chưa có tiêu chuẩn chính
                // thức cho ngưỡng dông theo CAPE, xem docs/tieu-chuan-khi-tuong.md).
                layer(WeatherLayers.THUNDER, "CAPE (năng lượng đối lưu)", "J/kg", "cape",
                        stops(0, "#f1f5f9", 300, "#fde68a", 1000, "#fb923c", 2500, "#ef4444", 3500, "#a21caf"),
                        List.of(0.0, 1000.0, 2500.0, 3500.0), 11, updatedAt),
                // Cảm giác nhiệt: như nhiệt độ, kéo dài phía nóng; mốc màu chỉ để hiển thị.
                layer(WeatherLayers.FEELS_LIKE, "Cảm giác nhiệt", "°C", "feelsLike",
                        stops(-10, "#3b82f6", 0, "#22d3ee", 15, "#4ade80", 25, "#facc15", 32, "#f97316", 41, "#dc2626", 50, "#7f1d1d"),
                        List.of(-10.0, 0.0, 15.0, 30.0, 41.0, 50.0), 12, updatedAt));
    }

    /** Các lớp mặc định theo sortOrder. */
    public List<LayerConfigResponse> layers() {
        return layers;
    }

    public Optional<LayerConfigResponse> layer(String key) {
        return layers.stream().filter(l -> l.key().equals(key)).findFirst();
    }

    private static WeatherLayerConfig layer(String key, String displayName, String unit, String metricField,
                                            List<List<Object>> stops, List<Double> ticks, int sortOrder, Instant updatedAt) {
        return WeatherLayerConfig.builder()
                .id(key)
                .displayName(displayName)
                .metricField(metricField)
                .unit(unit)
                .stops(stops)
                .ticks(ticks)
                .sortOrder(sortOrder)
                .active(true)
                .updatedAt(updatedAt)
                .build();
    }

    /** [giá trị, màu, giá trị, màu, ...] -> [[giá trị (double), "#rrggbb"], ...]. */
    private static List<List<Object>> stops(Object... values) {
        List<List<Object>> out = new ArrayList<>();
        for (int i = 0; i < values.length; i += 2) {
            out.add(List.of(((Number) values[i]).doubleValue(), values[i + 1]));
        }
        return List.copyOf(out);
    }
}
