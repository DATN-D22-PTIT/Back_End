package com.weather.service1.mapper;

import com.weather.service1.client.ForecastServiceClient;
import com.weather.service1.model.ForecastMetrics;
import com.weather.service1.model.ForecastPoint;
import com.weather.service1.model.ThunderRisk;
import com.weather.service1.util.MeteoUtils;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Một mốc giờ của service2 -> {@link ForecastPoint} theo đơn vị của luật cảnh báo: gió m/s -> km/h (× 3,6), xác suất mưa
 * 0–1 -> %, điểm sương lấy từ service2 (dew_point_2m), chỉ khi thiếu mới tính từ nhiệt độ + độ ẩm (Magnus,
 * {@link MeteoUtils#dewPoint}); cape, tuyết (cm), mức nguy cơ dông, ngày / đêm giữ nguyên.
 */
@Component
public class ForecastPointMapper {

    private static final double MS_TO_KMH = 3.6;

    public ForecastPoint toPoint(String regionCode, Instant issuedAt, ForecastServiceClient.HourlyItem i) {
        Double dew = i.dewPoint() != null ? i.dewPoint() : MeteoUtils.dewPoint(i.temperature(), i.humidity());
        Double probability = i.precipitationProbability() == null ? null
                : MeteoUtils.round1(i.precipitationProbability() * 100);
        ForecastMetrics m = new ForecastMetrics(i.temperature(), null, i.humidity(), dew, kmh(i.windSpeed()),
                kmh(i.windGusts()), i.precipitationMm(), probability, i.visibility(), null, i.cape(), i.snowfallCm(),
                ThunderRisk.parse(i.thunderRisk()), i.isDay());
        return ForecastPoint.builder().regionCode(regionCode).forecastTime(i.time()).issuedAt(issuedAt).metrics(m).build();
    }

    private static Double kmh(Double ms) {
        return ms == null ? null : MeteoUtils.round1(ms * MS_TO_KMH);
    }
}
