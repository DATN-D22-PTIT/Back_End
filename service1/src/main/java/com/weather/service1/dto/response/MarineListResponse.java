package com.weather.service1.dto.response;

import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.SeaState;

import java.util.List;

/**
 * Dự báo biển giờ hiện tại của mọi điểm (GET /api/v1/map/marine): generatedAt = lượt lấy dữ liệu mới nhất (ISO +07:00),
 * source = "Open-Meteo Marine". Đơn vị: sóng m, chu kỳ s, hướng độ, nhiệt độ nước °C, dòng chảy m/s, mực nước m; trường null =
 * thiếu số liệu.
 */
public record MarineListResponse(String generatedAt, String source, List<Point> points) {

    /**
     * Một điểm: kind COAST (ngoài khơi tỉnh ven biển, name = tên tỉnh) | SEA (vùng biển / đảo, name dịch theo ngôn ngữ);
     * seaState theo thang WMO / Douglas, warning null | WARNING (sóng &ge; 2 m, "sóng lớn" QĐ 18/2021) | DANGER (&gt; 4 m, WMO mã 6+).
     */
    public record Point(String id, String name, String provinceCode, String kind, double lat, double lon, String time,
                        Double waveHeight, Double waveDirection, Double wavePeriod, Double windWaveHeight,
                        Double swellWaveHeight, Double swellWaveDirection, Double swellWavePeriod,
                        Double seaSurfaceTemperature, Double currentVelocity, Double currentDirection, Double seaLevel,
                        SeaState seaState, AdvisoryLevel warning) {
    }
}
