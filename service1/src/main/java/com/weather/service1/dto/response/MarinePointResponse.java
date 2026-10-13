package com.weather.service1.dto.response;

import com.weather.service1.model.AdvisoryLevel;
import com.weather.service1.model.SeaState;

import java.util.List;

/**
 * Dự báo biển của một điểm (GET /api/v1/map/marine/{id}?hours=, /map/marine/nearest?province=): hourly từ giờ hiện tại
 * ({@code hours} mốc), daily theo ngày địa phương; generatedAt (ISO +07:00) / source kèm theo để ghi công. Đơn vị như
 * {@link MarineListResponse}.
 */
public record MarinePointResponse(PointRef point, String generatedAt, String source, List<Hour> hourly, List<Day> daily) {

    /** Thông tin điểm. */
    public record PointRef(String id, String name, String provinceCode, String kind, double lat, double lon) {
    }

    /** Một giờ (time ISO +07:00). */
    public record Hour(String time, Double waveHeight, Double waveDirection, Double wavePeriod, Double windWaveHeight,
                       Double swellWaveHeight, Double swellWaveDirection, Double swellWavePeriod,
                       Double seaSurfaceTemperature, Double currentVelocity, Double currentDirection, Double seaLevel,
                       SeaState seaState, AdvisoryLevel warning) {
    }

    /** Một ngày (yyyy-MM-dd): sóng lớn nhất (m), hướng sóng chủ đạo (độ), chu kỳ lớn nhất (s). */
    public record Day(String date, Double waveHeightMax, Double waveDirectionDominant, Double wavePeriodMax) {
    }
}
